package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.stock.client.LaborStatisticsClient;
import kr.co.marketry.domain.stock.dto.LaborStatisticsResponse.Observation;
import kr.co.marketry.domain.stock.dto.LaborStatisticsResponse.Series;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import org.junit.jupiter.api.Test;

class IndicatorValueCollectorTest {
    private final LaborStatisticsClient client = mock(LaborStatisticsClient.class);
    private final IndicatorValueCollector collector = new IndicatorValueCollector(client);

    @Test
    void 발표_전에는_전월_숫자만_있다() {
        MarketEvent cpi = release(MarketEventKind.CPI, "2027-01-13");
        MarketEvent jobs = release(MarketEventKind.JOBS, "2027-01-08");

        // 11월 지수 336.040은 1년 전 324.122보다 3.7% 높고, 일자리는 10월보다 6천 명 줄었다.
        assertThat(cpi.value()).isNull();
        assertThat(cpi.previousValue()).isEqualByComparingTo("3.7");
        assertThat(jobs.value()).isNull();
        assertThat(jobs.previousValue()).isEqualByComparingTo("-6");
    }

    @Test
    void 전월이_아직_발표되지_않은_다음_회차는_비워_둔다() {
        assertThat(release(MarketEventKind.CPI, "2027-02-11").previousValue()).isNull();
    }

    @Test
    void 새로_받으면_이번_숫자가_생기고_고쳐진_전월도_바뀐다() {
        when(client.fetch(any(), anyInt(), anyInt()))
                .thenReturn(List.of(new Series(
                        "CES0000000001",
                        List.of(
                                new Observation("2026", "M12", "159329"),
                                new Observation("2026", "M11", "159219"),
                                new Observation("2025", "M10", "-")))));

        collector.collect(2027);

        MarketEvent jobs = release(MarketEventKind.JOBS, "2027-01-08");
        assertThat(jobs.value()).isEqualByComparingTo("110");
        assertThat(jobs.previousValue()).isEqualByComparingTo("4");
    }

    @Test
    void 받지_못하면_마지막_숫자를_그대로_쓴다() {
        when(client.fetch(any(), anyInt(), anyInt())).thenThrow(new IllegalStateException("막힘"));

        assertThatThrownBy(() -> collector.collect(2027)).isInstanceOf(IllegalStateException.class);

        assertThat(release(MarketEventKind.CPI, "2027-01-13").previousValue()).isEqualByComparingTo("3.7");
    }

    private MarketEvent release(MarketEventKind kind, String date) {
        return collector.addValues(MarketEvent.release(kind, LocalDate.parse(date)));
    }
}
