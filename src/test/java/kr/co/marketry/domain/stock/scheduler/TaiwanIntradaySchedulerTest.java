package kr.co.marketry.domain.stock.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.stock.collector.TaiwanIntradayCollector;
import kr.co.marketry.domain.stock.service.TaiwanHistoryBackfillService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TaiwanIntradaySchedulerTest {
    private static final LocalDateTime OPEN = LocalDateTime.of(2026, 12, 30, 11, 0);

    private final TaiwanIntradayCollector collector = mock(TaiwanIntradayCollector.class);
    private final TaiwanHistoryBackfillService backfill = mock(TaiwanHistoryBackfillService.class);
    private final EscalationPublisher publisher = mock(EscalationPublisher.class);

    @BeforeEach
    void setUp() {
        haveBackfill(false);
        when(collector.collect(any())).thenReturn(new TaiwanIntradayCollector.Result(OPEN, 1, 1, 1, null));
    }

    private void haveBackfill(boolean running) {
        when(backfill.status()).thenReturn(new TaiwanHistoryBackfillService.Status(running, null, null, 0, null, null));
    }

    private TaiwanIntradayScheduler scheduler(boolean enabled) {
        return new TaiwanIntradayScheduler(collector, backfill, publisher, enabled);
    }

    @Test
    void 시세가_오기_시작할_때부터_거래소_종가_수집_전까지만_받는다() {
        scheduler(true).collect(OPEN.withHour(10).withMinute(15));
        scheduler(true).collect(OPEN.withHour(15).withMinute(10));
        verifyNoInteractions(collector);

        scheduler(true).collect(OPEN.withHour(10).withMinute(20));
        scheduler(true).collect(OPEN.withHour(15).withMinute(5));
        verify(collector, times(2)).collect(any());
    }

    @Test
    void 꺼져_있거나_과거_시세를_받는_중이면_받지_않는다() {
        scheduler(false).collect(OPEN);
        haveBackfill(true);
        scheduler(true).collect(OPEN);

        verifyNoInteractions(collector);
    }

    @Test
    void 세_번_이어서_실패해야_알린다() {
        when(collector.collect(any())).thenThrow(new IllegalStateException("실패"));
        var scheduler = scheduler(true);

        scheduler.collect(OPEN);
        scheduler.collect(OPEN.plusMinutes(5));
        verify(publisher, never()).report(any(), any());

        scheduler.collect(OPEN.plusMinutes(10));
        verify(publisher).report(any(), any());
    }
}
