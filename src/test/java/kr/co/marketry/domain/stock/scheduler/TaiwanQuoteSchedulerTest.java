package kr.co.marketry.domain.stock.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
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

    @BeforeEach
    void setUp() {
        when(backfill.status()).thenReturn(status(false));
    }

    @Test
    void 과거_받기가_도는_중이면_수집하지_않는다() {
        when(backfill.status()).thenReturn(status(true));

        new TaiwanQuoteScheduler(collector, backfill, publisher, true).collect(LATE);

        verifyNoInteractions(collector, publisher);
    }

    @Test
    void 꺼져_있으면_수집하지_않는다() {
        new TaiwanQuoteScheduler(collector, backfill, publisher, false).collect(LATE);

        verifyNoInteractions(collector);
    }

    @Test
    void 늦게까지_실패하면_하루에_한_번만_알린다() {
        when(collector.collectNew()).thenThrow(new IllegalStateException("실패"));
        var scheduler = new TaiwanQuoteScheduler(collector, backfill, publisher, true);

        scheduler.collect(EARLY);
        verify(publisher, never()).report(any(), any());

        scheduler.collect(LATE);
        scheduler.collect(LATE.plusMinutes(10));
        verify(publisher, times(1)).report(eq("대만"), any());
    }

    @Test
    void 종목_시세가_늦게까지_안_올라오면_알린다() {
        when(collector.collectNew()).thenReturn(new TaiwanQuoteCollector.Result(List.of(), "아직", true));

        new TaiwanQuoteScheduler(collector, backfill, publisher, true).collect(LATE);

        verify(publisher).report(eq("대만"), any());
    }

    @Test
    void 휴장일에는_알리지_않는다() {
        when(collector.collectNew()).thenReturn(new TaiwanQuoteCollector.Result(List.of(), "새 거래일이 없습니다", false));

        new TaiwanQuoteScheduler(collector, backfill, publisher, true).collect(LATE);

        verify(publisher, never()).report(any(), any());
    }

    private static TaiwanHistoryBackfillService.Status status(boolean running) {
        return new TaiwanHistoryBackfillService.Status(running, null, null, 0, null, null);
    }
}
