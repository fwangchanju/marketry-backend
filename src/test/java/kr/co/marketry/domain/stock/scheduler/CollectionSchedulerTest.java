package kr.co.marketry.domain.stock.scheduler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.notification.exception.TelegramSendException;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.notification.schedule.TelegramSendSchedule;
import kr.co.marketry.domain.notification.service.TelegramCollectionFailureNotifier;
import kr.co.marketry.domain.notification.service.TelegramReportDispatcher;
import kr.co.marketry.domain.stock.collector.MarketSnapshotCollector;
import kr.co.marketry.domain.stock.collector.StockInfoCollector;
import kr.co.marketry.domain.stock.collector.StockSuspensionCollector;
import kr.co.marketry.domain.stock.service.CalendarDayTimes;
import kr.co.marketry.domain.stock.service.MarketCalendarTimeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class CollectionSchedulerTest {
    private static final LocalDate DATE = LocalDate.of(2026, 1, 2);
    private final MarketSnapshotCollector snapshotCollector = Mockito.mock(MarketSnapshotCollector.class);
    private final TelegramReportDispatcher dispatcher = Mockito.mock(TelegramReportDispatcher.class);
    private final TelegramCollectionFailureNotifier failureNotifier =
            Mockito.mock(TelegramCollectionFailureNotifier.class);
    private final TelegramSendSchedule schedule = Mockito.mock(TelegramSendSchedule.class);
    private final MarketCalendarTimeService timeService = Mockito.mock(MarketCalendarTimeService.class);
    private final EscalationPublisher escalationPublisher = Mockito.mock(EscalationPublisher.class);
    private final StockInfoCollector stockInfoCollector = Mockito.mock(StockInfoCollector.class);
    private final StockSuspensionCollector stockSuspensionCollector = Mockito.mock(StockSuspensionCollector.class);
    private final CollectionScheduler scheduler = new CollectionScheduler(
            snapshotCollector,
            stockInfoCollector,
            stockSuspensionCollector,
            dispatcher,
            failureNotifier,
            schedule,
            escalationPublisher,
            timeService);

    @BeforeEach
    void 정상_시간표() {
        when(schedule.sendEnabled(any())).thenReturn(true);
        when(timeService.resolveForCollection(any(LocalDate.class))).thenAnswer(invocation -> {
            LocalDate date = invocation.getArgument(0);
            return new CalendarDayTimes(
                    false,
                    date.atTime(8, 0),
                    date.atTime(20, 0),
                    date.atTime(15, 30),
                    date.atTime(15, 30),
                    date.atTime(15, 40));
        });
    }

    @Test
    void 시작과_종료_정각은_수집하고_경계밖은_수집하지_않는다() {
        scheduler.collectMarketData(DATE.atTime(7, 55));
        scheduler.collectMarketData(DATE.atTime(8, 0));
        scheduler.collectMarketData(DATE.atTime(20, 0));
        scheduler.collectMarketData(DATE.atTime(20, 5));

        verify(snapshotCollector, never()).collect(DATE.atTime(7, 55));
        verify(snapshotCollector).collect(DATE.atTime(8, 0));
        verify(snapshotCollector).collect(DATE.atTime(20, 0));
        verify(snapshotCollector, never()).collect(DATE.atTime(20, 5));
    }

    @Test
    void 지연개장일은_10시전_수집과_발송을_생략한다() {
        when(timeService.resolveForCollection(DATE))
                .thenReturn(new CalendarDayTimes(
                        false,
                        DATE.atTime(10, 0),
                        DATE.atTime(20, 0),
                        DATE.atTime(16, 30),
                        DATE.atTime(16, 30),
                        DATE.atTime(16, 40)));

        scheduler.collectMarketData(DATE.atTime(8, 15));
        scheduler.collectMarketData(DATE.atTime(9, 15));

        verifyNoInteractions(snapshotCollector, dispatcher);
        scheduler.collectMarketData(DATE.atTime(10, 0));
        verify(snapshotCollector).collect(DATE.atTime(10, 0));
    }

    @Test
    void 국내_휴장일에는_국내_수집과_국내_리포트를_생략한다() {
        when(timeService.resolveForCollection(DATE))
                .thenReturn(new CalendarDayTimes(true, null, null, null, null, null));

        scheduler.collectMarketData(DATE.atTime(8, 15));
        scheduler.collectMarketData(DATE.atTime(20, 10));

        verifyNoInteractions(snapshotCollector, dispatcher, failureNotifier);
        verify(schedule, never()).due(any(), anyBoolean());
    }

    @Test
    void 국내_휴장일에도_일본_발송_시각이면_일본_지도를_보낸다() {
        LocalDateTime tick = DATE.atTime(9, 5);
        when(timeService.resolveForCollection(DATE))
                .thenReturn(new CalendarDayTimes(true, null, null, null, null, null));
        when(schedule.japanDue(tick)).thenReturn(true);

        scheduler.collectMarketData(tick);

        verify(dispatcher).sendJapanIfNew(tick);
        verify(dispatcher, never()).sendReport(any());
        verifyNoInteractions(snapshotCollector, failureNotifier);
    }

    @Test
    void 지연개장일은_국내_수집_전이라도_일본_발송_시각이면_일본_지도만_보낸다() {
        LocalDateTime tick = DATE.atTime(9, 5);
        when(timeService.resolveForCollection(DATE))
                .thenReturn(new CalendarDayTimes(
                        false,
                        DATE.atTime(10, 0),
                        DATE.atTime(20, 0),
                        DATE.atTime(16, 30),
                        DATE.atTime(16, 30),
                        DATE.atTime(16, 40)));
        when(schedule.japanDue(tick)).thenReturn(true);

        scheduler.collectMarketData(tick);

        verify(dispatcher).sendJapanIfNew(tick);
        verify(dispatcher, never()).sendReport(any());
        verifyNoInteractions(snapshotCollector);
    }

    @Test
    void 일본_발송_시각이_아니면_일본_지도를_보내지_않는다() {
        scheduler.collectMarketData(DATE.atTime(9, 15));

        verify(dispatcher, never()).sendJapanIfNew(any());
    }

    @Test
    void 한국만_꺼져_있으면_일본_지도만_보낸다() {
        LocalDateTime tick = DATE.atTime(9, 5);
        when(schedule.sendEnabled(Country.KR)).thenReturn(false);
        when(schedule.due(tick, true)).thenReturn(true);
        when(schedule.japanDue(tick)).thenReturn(true);

        scheduler.collectMarketData(tick);

        verify(dispatcher, never()).sendReport(any());
        verify(dispatcher).sendJapanIfNew(tick);
    }

    @Test
    void 일본만_꺼져_있으면_한국_지도만_보낸다() {
        LocalDateTime tick = DATE.atTime(9, 5);
        when(schedule.sendEnabled(Country.JP)).thenReturn(false);
        when(schedule.due(tick, true)).thenReturn(true);
        when(schedule.japanDue(tick)).thenReturn(true);

        scheduler.collectMarketData(tick);

        verify(dispatcher).sendReport(tick);
        verify(dispatcher, never()).sendJapanIfNew(any());
    }

    @Test
    void 발송_스위치가_꺼져_있으면_일본_지도도_보내지_않는다() {
        LocalDateTime tick = DATE.atTime(9, 5);
        when(schedule.sendEnabled(any())).thenReturn(false);
        when(schedule.japanDue(tick)).thenReturn(true);

        scheduler.collectMarketData(tick);

        verify(dispatcher, never()).sendJapanIfNew(any());
    }

    @Test
    void 국내_지도를_보내는_tick에도_일본_지도는_국내_결과와_무관하게_따로_요청한다() {
        LocalDateTime tick = DATE.atTime(9, 5);
        when(schedule.due(tick, true)).thenReturn(true);
        when(schedule.japanDue(tick)).thenReturn(true);
        when(dispatcher.sendReport(tick)).thenReturn(false);

        scheduler.collectMarketData(tick);

        verify(dispatcher).sendReport(tick);
        verify(dispatcher).sendJapanIfNew(tick);
    }

    @Test
    void 마지막_20시10분_국내_지도_발송은_실제_당일_수집시각을_사용한다() {
        when(schedule.due(DATE.atTime(20, 10), false)).thenReturn(true);

        scheduler.collectMarketData(DATE.atTime(19, 55));
        scheduler.collectMarketData(DATE.atTime(20, 10));

        verify(dispatcher).sendReport(DATE.atTime(19, 55));
        verify(snapshotCollector, never()).collect(DATE.atTime(20, 10));
    }

    @Test
    void 당일_수집없이_20시10분만_호출되면_전날_데이터를_보내지_않는다() {
        when(schedule.due(any(), anyBoolean())).thenReturn(true);
        scheduler.collectMarketData(DATE.minusDays(1).atTime(20, 0));
        Mockito.clearInvocations(dispatcher, failureNotifier);

        scheduler.collectMarketData(DATE.atTime(20, 10));

        verifyNoInteractions(dispatcher, failureNotifier);
    }

    @Test
    void 마지막_수집실패는_20시10분에_당일_실패알림을_보낸다() {
        doThrow(new RuntimeException("collection failed"))
                .when(snapshotCollector)
                .collect(DATE.atTime(20, 0));
        when(schedule.due(DATE.atTime(20, 10), false)).thenReturn(true);

        scheduler.collectMarketData(DATE.atTime(20, 0));
        assertEquals(DATE.atTime(20, 0), scheduler.lastCollectionStatus().snapshotTime());
        assertFalse(scheduler.lastCollectionStatus().success());
        assertEquals("RuntimeException", scheduler.lastCollectionStatus().failureCode());
        scheduler.collectMarketData(DATE.atTime(20, 10));

        verify(failureNotifier).notify(DATE.atTime(20, 0));
        verify(dispatcher, never()).sendReport(any());
    }

    @Test
    void 다음_수집이_성공하면_진단실패코드를_지운다() {
        doThrow(new RuntimeException("collection failed"))
                .when(snapshotCollector)
                .collect(DATE.atTime(8, 0));

        scheduler.collectMarketData(DATE.atTime(8, 0));
        scheduler.collectMarketData(DATE.atTime(8, 5));

        assertTrue(scheduler.lastCollectionStatus().success());
        assertEquals(DATE.atTime(8, 5), scheduler.lastCollectionStatus().snapshotTime());
        assertEquals(null, scheduler.lastCollectionStatus().failureCode());
    }

    @Test
    void 전날_실패결과가_오늘_성공발송을_막지_않는다() {
        doThrow(new RuntimeException("collection failed"))
                .when(snapshotCollector)
                .collect(DATE.minusDays(1).atTime(20, 0));
        when(schedule.due(DATE.atTime(8, 10), true)).thenReturn(true);
        scheduler.collectMarketData(DATE.minusDays(1).atTime(20, 0));

        scheduler.collectMarketData(DATE.atTime(8, 10));

        verify(dispatcher).sendReport(DATE.atTime(8, 10));
        verifyNoInteractions(failureNotifier);
    }

    @Test
    void 발송_스위치가_꺼져_있으면_국내_지도를_보내지_않는다() {
        LocalDateTime tick = DATE.atTime(8, 15);
        when(schedule.sendEnabled(any())).thenReturn(false);
        when(schedule.due(tick, true)).thenReturn(true);

        scheduler.collectMarketData(tick);

        verifyNoInteractions(dispatcher);
    }

    @Test
    void 발송_스위치가_꺼져_있어도_수집실패_알림은_보낸다() {
        doThrow(new RuntimeException("collection failed"))
                .when(snapshotCollector)
                .collect(DATE.atTime(20, 0));
        when(schedule.sendEnabled(any())).thenReturn(false);
        when(schedule.due(DATE.atTime(20, 10), false)).thenReturn(true);

        scheduler.collectMarketData(DATE.atTime(20, 0));
        scheduler.collectMarketData(DATE.atTime(20, 10));

        verify(failureNotifier).notify(DATE.atTime(20, 0));
        verifyNoInteractions(dispatcher);
    }

    @Test
    void 정기_국내_지도_전송실패는_국내_지도_이미지_발송_실패로_알린다() {
        LocalDateTime tick = DATE.atTime(8, 5);
        when(schedule.due(tick, true)).thenReturn(true);
        doThrow(new TelegramSendException("HttpServerErrorException", "502"))
                .when(dispatcher)
                .sendReport(tick);

        scheduler.collectMarketData(tick);

        verify(escalationPublisher)
                .report(eq("국내 지도"), argThat(e -> e.getErrorCode() == ErrorCode.TELEGRAM_IMAGE_SEND_FAILED));
    }

    @Test
    void 정기_발송의_다른_오류는_기존_수집기_실패로_알린다() {
        LocalDateTime tick = DATE.atTime(8, 5);
        when(schedule.due(tick, true)).thenReturn(true);
        doThrow(new RuntimeException("boom")).when(dispatcher).sendReport(tick);

        scheduler.collectMarketData(tick);

        verify(escalationPublisher)
                .report(eq("홈텔레그램발송"), argThat(e -> e.getErrorCode() == ErrorCode.COLLECTOR_EXECUTION_FAILED));
    }

    @Test
    void 수집중_휴장_시간표가_적재되면_다음_tick부터_수집을_생략한다() {
        when(timeService.resolveForCollection(DATE))
                .thenReturn(
                        new CalendarDayTimes(
                                false,
                                DATE.atTime(8, 0),
                                DATE.atTime(20, 0),
                                DATE.atTime(15, 30),
                                DATE.atTime(15, 30),
                                DATE.atTime(15, 40)),
                        new CalendarDayTimes(true, null, null, null, null, null));

        scheduler.collectMarketData(DATE.atTime(8, 0));
        scheduler.collectMarketData(DATE.atTime(8, 5));

        verify(snapshotCollector).collect(DATE.atTime(8, 0));
        verify(snapshotCollector, never()).collect(DATE.atTime(8, 5));
    }

    @Test
    void 평일_07시_종목동기화는_유지한다() {
        scheduler.syncStockInfo();

        verify(stockInfoCollector).sync();
        verify(stockSuspensionCollector).sync();
        verifyNoInteractions(timeService);
    }

    @Test
    void 정규장이_열린_시각만_1분_뒤에_다시_받는다() {
        when(timeService.findRegularMarketStart(DATE)).thenReturn(Optional.of(DATE.atTime(10, 0)));

        scheduler.recollectOpening(DATE.atTime(9, 0));
        verifyNoInteractions(snapshotCollector);

        scheduler.recollectOpening(DATE.atTime(10, 0));
        verify(snapshotCollector).recollectOpening(DATE.atTime(10, 0));
    }

    @Test
    void 휴장일에는_개장_시세를_다시_받지_않는다() {
        when(timeService.findRegularMarketStart(DATE)).thenReturn(Optional.empty());

        scheduler.recollectOpening(DATE.atTime(9, 0));

        verifyNoInteractions(snapshotCollector);
    }
}
