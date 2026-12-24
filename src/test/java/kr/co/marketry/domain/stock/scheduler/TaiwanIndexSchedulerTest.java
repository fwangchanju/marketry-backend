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
import kr.co.marketry.domain.stock.collector.TaiwanIndexCollector;
import org.junit.jupiter.api.Test;

class TaiwanIndexSchedulerTest {
    private static final LocalDateTime OPEN = LocalDateTime.of(2026, 12, 24, 11, 2);

    private final TaiwanIndexCollector collector = mock(TaiwanIndexCollector.class);
    private final EscalationPublisher publisher = mock(EscalationPublisher.class);

    @Test
    void 장중과_마감_뒤_한_시간까지만_받는다() {
        var scheduler = new TaiwanIndexScheduler(collector, publisher, true);

        scheduler.collect(OPEN.withHour(10).withMinute(2));
        scheduler.collect(OPEN.withHour(15).withMinute(32));
        verifyNoInteractions(collector);

        scheduler.collect(OPEN.withHour(10).withMinute(7));
        scheduler.collect(OPEN.withHour(15).withMinute(27));
        verify(collector, times(2)).collect(any());
    }

    @Test
    void 꺼져_있으면_받지_않는다() {
        new TaiwanIndexScheduler(collector, publisher, false).collect(OPEN);

        verifyNoInteractions(collector);
    }

    @Test
    void 켜질_때_한_번_받고_실패해도_알리지_않는다() {
        new TaiwanIndexScheduler(collector, publisher, false).collectOnStartup();
        verifyNoInteractions(collector);

        when(collector.collectLatest(any())).thenThrow(new IllegalStateException("실패"));
        new TaiwanIndexScheduler(collector, publisher, true).collectOnStartup();
        verify(collector).collectLatest(any());
        verifyNoInteractions(publisher);
    }

    @Test
    void 세_번_이어서_실패해야_알린다() {
        when(collector.collect(any())).thenThrow(new IllegalStateException("실패"));
        var scheduler = new TaiwanIndexScheduler(collector, publisher, true);

        scheduler.collect(OPEN);
        scheduler.collect(OPEN.plusMinutes(5));
        verify(publisher, never()).report(any(), any());

        scheduler.collect(OPEN.plusMinutes(10));
        verify(publisher).report(any(), any());
    }
}
