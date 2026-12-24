package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.domain.stock.dto.DayFlow;
import kr.co.marketry.domain.stock.dto.DayFlow.Point;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.repository.SectorPriceSnapshotRepository;
import org.junit.jupiter.api.Test;

class DayFlowServiceTest {
    private static final LocalDateTime OPEN = LocalDateTime.of(2026, 12, 23, 9, 0);
    private static final LocalDateTime NEXT = OPEN.plusMinutes(5);

    private final OverseasStockQuoteRepository overseas = mock(OverseasStockQuoteRepository.class);
    private final DayFlowService service = new DayFlowService(mock(SectorPriceSnapshotRepository.class), overseas);

    @Test
    void 시각_순서로_맞추고_저장되지_않은_칸은_비워_둔다() {
        when(overseas.findFlowPoints("JAPAN", OPEN, NEXT))
                .thenReturn(List.of(
                        new Point("A", NEXT, new BigDecimal("1.2350")),
                        new Point("A", OPEN, new BigDecimal("-0.5000")),
                        new Point("B", NEXT, new BigDecimal("3.0000")),
                        new Point("B", OPEN, null)));

        DayFlow flow = service.findOverseas("JAPAN", OPEN, NEXT);

        assertThat(flow.times()).containsExactly(OPEN, NEXT);
        assertThat(flow.changeRates().get("A")).containsExactly(new BigDecimal("-0.50"), new BigDecimal("1.24"));
        assertThat(flow.changeRates().get("B")).containsExactly(null, new BigDecimal("3.00"));
    }

    @Test
    void 마지막_시각까지_저장된_응답만_보관한다() {
        DayFlow flow = DayFlow.from(List.of(new Point("A", OPEN, BigDecimal.ONE)));

        assertThat(flow.isCompleteUntil(OPEN)).isTrue();
        assertThat(flow.isCompleteUntil(NEXT)).isFalse();
        assertThat(DayFlow.from(List.of()).isCompleteUntil(OPEN)).isFalse();
    }

    @Test
    void 하루를_넘거나_거꾸로인_구간은_거절한다() {
        assertThatThrownBy(() -> service.findKorea(OPEN, OPEN.plusDays(1))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.findKorea(NEXT, OPEN)).isInstanceOf(BadRequestException.class);
    }
}
