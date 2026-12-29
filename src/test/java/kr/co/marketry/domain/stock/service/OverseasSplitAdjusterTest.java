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
import kr.co.marketry.domain.stock.client.QuoteSource.Split;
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

    private static final LocalDate SPLIT_DAY = LocalDate.of(2026, 12, 29);

    private static OverseasStockQuote quote(
            String time, String price, String lastPrice, String changeRate, String value) {
        return OverseasStockQuote.create(
                new OverseasStockQuoteId("USA", "SNDK", java.time.LocalDateTime.parse(time)),
                new BigDecimal(price),
                new BigDecimal(lastPrice),
                new BigDecimal(changeRate),
                new BigDecimal(value));
    }

    private static DailyBar splitBar(String date, String close, String factor) {
        DailyBar bar = bar(date, close);
        return new DailyBar(
                bar.date(),
                bar.open(),
                bar.high(),
                bar.low(),
                bar.close(),
                bar.volume(),
                new Split(SPLIT_DAY, new BigDecimal(factor)));
    }

    // 2026-12-29 호리바(5대 1): 야후가 분할 전날 하루만 새 기준으로 주고 그 앞은 옛 가격으로 뒀다.
    private static List<DailyBar> partlyAdjustedBars() {
        return List.of(
                bar("2026-12-24", "20915"),
                bar("2026-12-25", "20550"),
                bar("2026-12-28", "4085"),
                splitBar("2026-12-29", "4031", "0.2"));
    }

    @Test
    void 야후가_분할_전날만_바꿔_줘도_분할_정보로_앞의_가격과_당일_등락률과_시가총액을_고친다() {
        OverseasStockDaily older = daily("2026-12-25", "20550");
        OverseasStockDaily previous = daily("2026-12-28", "20425");
        OverseasStockDaily today = daily("2026-12-29", "4033");
        given(daily("2026-12-24", "20915"), older, previous, today);
        OverseasStockQuote close = quote("2026-12-28T15:30:00", "20425", "20550", "-0.61", "858290260875");
        OverseasStockQuote first = quote("2026-12-29T09:10:00", "4048", "20425", "-80.18", "170103254640");
        OverseasStockQuote latest = quote("2026-12-29T10:45:00", "4033", "20425", "-80.25", "169472931315");
        when(quotes.findAllByIdMarketAndIdStockCode("USA", "SNDK")).thenReturn(List.of(close, first, latest));

        assertThat(adjuster.adjustPast("USA", "SNDK", SPLIT_DAY, partlyAdjustedBars()))
                .isTrue();
        // 다시 불러도, 야후가 앞 날짜까지 모두 바꾼 뒤에 불러도 더 고치지 않는다.
        assertThat(adjuster.adjustPast("USA", "SNDK", SPLIT_DAY, partlyAdjustedBars()))
                .isFalse();
        assertThat(adjuster.adjustPast(
                        "USA",
                        "SNDK",
                        SPLIT_DAY,
                        List.of(
                                bar("2026-12-24", "4183"),
                                bar("2026-12-25", "4110"),
                                bar("2026-12-28", "4085"),
                                splitBar("2026-12-29", "4031", "0.2"))))
                .isFalse();

        assertThat(older.getClosePrice()).isEqualByComparingTo("4110");
        assertThat(previous.getClosePrice()).isEqualByComparingTo("4085");
        assertThat(today.getClosePrice()).isEqualByComparingTo("4033");
        assertThat(close.getCurrentPrice()).isEqualByComparingTo("4085");
        assertThat(close.getTotalMarketValue()).isEqualByComparingTo("858290260875");
        assertThat(first.getLastPrice()).isEqualByComparingTo("4085");
        assertThat(first.getChangeRate()).isEqualByComparingTo("-0.91");
        assertThat(first.getTotalMarketValue()).isEqualByComparingTo("850516273200");
        assertThat(latest.getChangeRate()).isEqualByComparingTo("-1.27");
        assertThat(latest.getTotalMarketValue()).isEqualByComparingTo("847364656575");
    }

    @Test
    void 앞의_가격이_이미_맞아도_분할일에_잘못_저장한_시세는_고치고_맞는_줄은_둔다() {
        given(daily("2026-12-25", "4110"), daily("2026-12-28", "4085"));
        OverseasStockQuote close = quote("2026-12-28T15:30:00", "4085", "4110", "-0.61", "858290260875");
        OverseasStockQuote wrong = quote("2026-12-29T09:10:00", "4048", "20425", "-80.18", "170103254640");
        OverseasStockQuote right = quote("2026-12-29T15:30:00", "4085", "4085", "0.00", "858290260875");
        when(quotes.findAllByIdMarketAndIdStockCode("USA", "SNDK")).thenReturn(List.of(close, wrong, right));

        assertThat(adjuster.adjustPast("USA", "SNDK", SPLIT_DAY, partlyAdjustedBars()))
                .isTrue();

        assertThat(wrong.getChangeRate()).isEqualByComparingTo("-0.91");
        assertThat(wrong.getTotalMarketValue()).isEqualByComparingTo("850516273200");
        assertThat(right.getTotalMarketValue()).isEqualByComparingTo("858290260875");
        assertThat(close.getCurrentPrice()).isEqualByComparingTo("4085");
    }

    @Test
    void 야후가_앞_일봉을_하나도_안_바꿨어도_분할일_가격이_비율만큼_떨어졌으면_고친다() {
        OverseasStockDaily previous = daily("2026-12-28", "20425");
        given(daily("2026-12-25", "20550"), previous);

        assertThat(adjuster.adjustPast(
                        "USA",
                        "SNDK",
                        SPLIT_DAY,
                        List.of(
                                bar("2026-12-25", "20550"),
                                bar("2026-12-28", "20425"),
                                splitBar("2026-12-29", "4031", "0.2"))))
                .isTrue();
        assertThat(previous.getClosePrice()).isEqualByComparingTo("4085");
    }

    @Test
    void 분할_정보가_없는_범위를_다시_봐도_이미_고친_가격을_되돌리지_않는다() {
        OverseasStockDaily older = daily("2026-12-25", "4110");
        given(daily("2026-12-24", "4183"), older, daily("2026-12-28", "4085"));

        assertThat(adjuster.adjustPast(
                        "USA",
                        "SNDK",
                        LocalDate.of(2026, 12, 28),
                        List.of(bar("2026-12-24", "20915"), bar("2026-12-25", "20550"), bar("2026-12-28", "4085"))))
                .isFalse();
        assertThat(older.getClosePrice()).isEqualByComparingTo("4110");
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
