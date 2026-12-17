package kr.co.marketry.domain.stock.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.notification.schedule.TelegramSendSchedule;
import kr.co.marketry.domain.notification.service.MapReportSender.CloseMap;
import kr.co.marketry.domain.notification.service.TelegramReportDispatcher;
import kr.co.marketry.domain.stock.collector.TaiwanQuoteCollector;
import kr.co.marketry.domain.stock.service.TaiwanHistoryBackfillService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TaiwanQuoteSchedulerTest {
    private static final LocalDateTime EARLY = LocalDateTime.of(2026, 12, 10, 16, 0);
    private static final LocalDateTime LATE = LocalDateTime.of(2026, 12, 10, 18, 30);

    private final TaiwanQuoteCollector collector = mock(TaiwanQuoteCollector.class);
    private final TaiwanHistoryBackfillService backfill = mock(TaiwanHistoryBackfillService.class);
    private final EscalationPublisher publisher = mock(EscalationPublisher.class);
    private final TelegramReportDispatcher dispatcher = mock(TelegramReportDispatcher.class);
    private final TelegramSendSchedule sendSchedule = mock(TelegramSendSchedule.class);

    @BeforeEach
    void setUp() {
        when(backfill.status()).thenReturn(status(false));
        when(sendSchedule.sendEnabled(Country.TW)).thenReturn(true);
    }

    private TaiwanQuoteScheduler scheduler(boolean enabled) {
        return new TaiwanQuoteScheduler(collector, backfill, publisher, dispatcher, sendSchedule, enabled);
    }

    @Test
    void 종가를_저장한_회차에서_지도를_한_번만_보낸다() {
        when(collector.collectNew())
                .thenReturn(
                        saved(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10)),
                        new TaiwanQuoteCollector.Result(List.of(), "새 거래일이 없습니다", false));
        var scheduler = scheduler(true);

        scheduler.collect(EARLY);
        scheduler.collect(EARLY.plusMinutes(10));

        verify(dispatcher, times(1)).sendClose(CloseMap.TAIWAN);
    }

    @Test
    void 오후_3시_20분_전에는_수집하지_않는다() {
        var scheduler = scheduler(true);

        scheduler.collect(LocalDateTime.of(2026, 12, 10, 15, 10));

        verifyNoInteractions(collector, dispatcher, publisher);
    }

    @Test
    void 밀린_날만_저장하고_오늘_시세를_기다리는_중이면_보내지_않는다() {
        when(collector.collectNew())
                .thenReturn(new TaiwanQuoteCollector.Result(List.of(LocalDate.of(2026, 12, 9)), "아직", true));

        scheduler(true).collect(EARLY);

        verifyNoInteractions(dispatcher);
    }

    @Test
    void 발송_스위치가_꺼져_있으면_저장해도_보내지_않는다() {
        when(sendSchedule.sendEnabled(Country.TW)).thenReturn(false);
        when(collector.collectNew()).thenReturn(saved(LocalDate.of(2026, 12, 10)));

        scheduler(true).collect(EARLY);

        verifyNoInteractions(dispatcher);
    }

    @Test
    void 지도_발송이_실패해도_수집_실패로_알리지_않는다() {
        when(collector.collectNew()).thenReturn(saved(LocalDate.of(2026, 12, 10)));
        doThrow(new IllegalStateException("발송 실패")).when(dispatcher).sendClose(CloseMap.TAIWAN);

        scheduler(true).collect(LATE);

        verify(publisher, never()).report(any(), any());
    }

    private static TaiwanQuoteCollector.Result saved(LocalDate... days) {
        return new TaiwanQuoteCollector.Result(List.of(days), null, false);
    }

    @Test
    void 과거_받기가_도는_중이면_수집하지_않는다() {
        when(backfill.status()).thenReturn(status(true));

        scheduler(true).collect(LATE);

        verifyNoInteractions(collector, publisher);
    }

    @Test
    void 꺼져_있으면_수집하지_않는다() {
        scheduler(false).collect(LATE);

        verifyNoInteractions(collector);
    }

    @Test
    void 늦게까지_실패하면_하루에_한_번만_알린다() {
        when(collector.collectNew()).thenThrow(new IllegalStateException("실패"));
        var scheduler = scheduler(true);

        scheduler.collect(EARLY);
        verify(publisher, never()).report(any(), any());

        scheduler.collect(LATE);
        scheduler.collect(LATE.plusMinutes(10));
        verify(publisher, times(1)).report(eq("대만"), any());
    }

    @Test
    void 종목_시세가_늦게까지_안_올라오면_알린다() {
        when(collector.collectNew()).thenReturn(new TaiwanQuoteCollector.Result(List.of(), "아직", true));

        scheduler(true).collect(LATE);

        verify(publisher).report(eq("대만"), any());
    }

    @Test
    void 휴장일에는_알리지_않는다() {
        when(collector.collectNew()).thenReturn(new TaiwanQuoteCollector.Result(List.of(), "새 거래일이 없습니다", false));

        scheduler(true).collect(LATE);

        verify(publisher, never()).report(any(), any());
    }

    private static TaiwanHistoryBackfillService.Status status(boolean running) {
        return new TaiwanHistoryBackfillService.Status(running, null, null, 0, null, null);
    }
}
