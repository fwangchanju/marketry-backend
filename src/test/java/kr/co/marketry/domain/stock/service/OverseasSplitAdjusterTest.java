package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import org.junit.jupiter.api.Test;

class OverseasSplitAdjusterTest {
    private final OverseasStockQuoteRepository quotes = mock(OverseasStockQuoteRepository.class);
    private final OverseasStockDailyRepository dailies = mock(OverseasStockDailyRepository.class);
    private final OverseasSplitAdjuster adjuster = new OverseasSplitAdjuster(quotes, dailies);

    private static OverseasStockDaily daily(String date, String close) {
        BigDecimal price = new BigDecimal(close);
        LocalDate day = LocalDate.parse(date);
        return OverseasStockDaily.create("USA", "SNDK", day, price, price, price, price, 1000, day.atTime(20, 0));
    }

    private static DailyBar bar(String date, String close) {
        BigDecimal price = new BigDecimal(close);
        return new DailyBar(LocalDate.parse(date), price, price, price, price, 8000);
    }

    private void given(OverseasStockDaily... rows) {
        when(dailies.findByIdMarketAndIdStockCodeAndIdTradeDateGreaterThanEqualOrderByIdTradeDateAsc(
                        eq("USA"), eq("SNDK"), any()))
                .thenReturn(List.of(rows));
        when(dailies.findAllByIdMarketAndIdStockCode("USA", "SNDK")).thenReturn(List.of(rows));
    }

    @Test
    void 분할일_앞의_시세와_일봉을_같은_비율로_고치고_시가총액은_두며_두_번_고치지_않는다() {
        OverseasStockDaily first = daily("2026-11-18", "776.22");
        OverseasStockDaily second = daily("2026-11-19", "755.16");
        given(first, second);
        OverseasStockQuote quote = OverseasStockQuote.create(
                new OverseasStockQuoteId(
                        "USA", "SNDK", LocalDate.of(2026, 11, 19).atTime(16, 0)),
                new BigDecimal("755.16"),
                new BigDecimal("776.22"),
                new BigDecimal("-2.71"),
                new BigDecimal("107451241163"));
        when(quotes.findAllByIdMarketAndIdStockCode("USA", "SNDK")).thenReturn(List.of(quote));
        List<DailyBar> bars = List.of(bar("2026-11-18", "97.0275"), bar("2026-11-19", "94.395"));
        LocalDate splitDay = LocalDate.of(2026, 11, 20);

        assertThat(adjuster.adjustPast("USA", "SNDK", splitDay, bars)).isTrue();
        assertThat(second.getClosePrice()).isEqualByComparingTo("94.40");
        assertThat(second.getVolume()).isEqualTo(8000);
        assertThat(quote.getCurrentPrice()).isEqualByComparingTo("94.40");
        assertThat(quote.getLastPrice()).isEqualByComparingTo("97.03");
        assertThat(quote.getTotalMarketValue()).isEqualByComparingTo("107451241163");

        assertThat(adjuster.adjustPast("USA", "SNDK", splitDay, bars)).isFalse();
        assertThat(second.getClosePrice()).isEqualByComparingTo("94.40");
    }

    @Test
    void 분할이_며칠_전이면_분할일부터의_값은_그대로_둔다() {
        OverseasStockDaily before = daily("2026-11-19", "755.16");
        OverseasStockDaily splitDay = daily("2026-11-20", "79.24");
        given(daily("2026-11-18", "776.22"), before, splitDay);

        boolean adjusted = adjuster.adjustPast(
                "USA",
                "SNDK",
                LocalDate.of(2026, 11, 23),
                List.of(bar("2026-11-18", "97.0275"), bar("2026-11-19", "94.395"), bar("2026-11-20", "79.24")));

        assertThat(adjusted).isTrue();
        assertThat(before.getClosePrice()).isEqualByComparingTo("94.40");
        assertThat(splitDay.getClosePrice()).isEqualByComparingTo("79.24");
    }

    @Test
    void 실제_급락이나_하루치_값_차이는_고치지_않는다() {
        given(daily("2026-11-18", "100"), daily("2026-11-19", "98"), daily("2026-11-20", "60"));
        LocalDate today = LocalDate.of(2026, 11, 23);

        assertThat(adjuster.adjustPast(
                        "USA",
                        "SNDK",
                        today,
                        List.of(bar("2026-11-18", "100"), bar("2026-11-19", "98"), bar("2026-11-20", "60"))))
                .isFalse();
        assertThat(adjuster.adjustPast(
                        "USA",
                        "SNDK",
                        today,
                        List.of(bar("2026-11-18", "100"), bar("2026-11-19", "90"), bar("2026-11-20", "60"))))
                .isFalse();
    }

    @Test
    void 전일_종가와_크게_벌어진_가격만_분할을_의심한다() {
        assertThat(OverseasSplitAdjuster.isJump(new BigDecimal("755"), new BigDecimal("94")))
                .isTrue();
        assertThat(OverseasSplitAdjuster.isJump(new BigDecimal("100"), new BigDecimal("85")))
                .isFalse();
        assertThat(OverseasSplitAdjuster.isJump(null, new BigDecimal("85"))).isFalse();
    }
}
