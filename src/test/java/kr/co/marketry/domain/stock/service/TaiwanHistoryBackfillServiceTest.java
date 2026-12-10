package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.stock.collector.TaiwanQuoteCollector;
import kr.co.marketry.domain.stock.collector.TaiwanQuoteCollector.Result;
import org.junit.jupiter.api.Test;

class TaiwanHistoryBackfillServiceTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 9);

    private final TaiwanQuoteCollector collector = mock(TaiwanQuoteCollector.class);
    private final TaiwanHistoryBackfillService service = new TaiwanHistoryBackfillService(collector) {
        @Override
        void pause(Duration duration) {}
    };

    @Test
    void 매일_수집이_돌고_있으면_기다렸다가_이어_받는다() {
        when(collector.collect(any(), any(), any()))
                .thenReturn(new Result(List.of(), TaiwanQuoteCollector.BUSY, false))
                .thenReturn(new Result(List.of(DAY), null, false));

        service.run(DAY, DAY);

        verify(collector, times(2)).collect(any(), any(), any());
        assertThat(service.status().running()).isFalse();
        assertThat(service.status().stopReason()).isNull();
    }

    @Test
    void 진전_없이_계속_실패하면_멈춘다() {
        when(collector.collect(any(), any(), any())).thenThrow(new IllegalStateException("실패"));

        service.run(DAY, DAY);

        verify(collector, times(5)).collect(any(), any(), any());
        assertThat(service.status().stopReason()).isEqualTo("실패");
    }
}
