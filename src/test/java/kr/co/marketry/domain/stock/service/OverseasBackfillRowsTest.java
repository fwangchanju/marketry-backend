package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.util.OverseasQuoteMath;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OverseasBackfillRowsTest {
    private final OverseasStockQuoteRepository quotes = mock(OverseasStockQuoteRepository.class);

    private static DailyBar bar(String date, String close) {
        BigDecimal price = new BigDecimal(close);
        return new DailyBar(LocalDate.parse(date), price, price, price, price, 1);
    }

    @Test
    void 시가총액은_최신값을_주가_비율로_환산한다() {
        var value = OverseasQuoteMath.marketValueOf(
                new BigDecimal("39315789530794"), new BigDecimal("3338"), new BigDecimal("1669"));

        assertThat(value).isEqualByComparingTo("19657894765397");
    }

    @Test
    void 시작일_앞은_전일_종가로만_쓰고_첫_봉은_저장하지_않는다() {
        List<DailyBar> bars = List.of(bar("2019-12-26", "90"), bar("2019-12-27", "100"), bar("2019-12-30", "110"));

        var rows = OverseasBackfillRows.toQuotes(
                "JAPAN",
                LocalTime.of(15, 30),
                "7203",
                bars,
                new BigDecimal("1100"),
                new BigDecimal("110"),
                LocalDate.of(2019, 12, 27));

        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().getLastPrice()).isEqualByComparingTo("90");
        assertThat(rows.getFirst().getChangeRate()).isEqualByComparingTo("11.11");
        assertThat(rows.getLast().getTotalMarketValue()).isEqualByComparingTo("1100");
        assertThat(rows.getFirst().getId().getSnapshotTime().toLocalTime().toString())
                .isEqualTo("15:30");
    }

    @Test
    void 상장일에는_전일_종가가_없어_저장하지_않는다() {
        List<DailyBar> bars = List.of(bar("2024-12-18", "100"), bar("2024-12-19", "110"));

        var rows = OverseasBackfillRows.toQuotes(
                "JAPAN",
                LocalTime.of(15, 30),
                "285A",
                bars,
                new BigDecimal("1100"),
                new BigDecimal("110"),
                LocalDate.of(2019, 12, 27));

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getId().getSnapshotTime().toLocalDate()).isEqualTo(LocalDate.of(2024, 12, 19));
    }

    @Test
    void 시가총액_날짜의_종가를_찾는다() {
        List<DailyBar> bars = List.of(bar("2026-11-05", "100"), bar("2026-11-06", "110"));

        assertThat(OverseasQuoteMath.closeOn(bars, LocalDate.of(2026, 11, 8))).isEqualByComparingTo("110");
        assertThat(OverseasQuoteMath.closeOn(bars, LocalDate.of(2026, 11, 5))).isEqualByComparingTo("100");
    }

    @Test
    void 일봉은_시작일_앞의_봉을_빼고_시가_고가_저가_거래량까지_저장한다() {
        List<DailyBar> bars = List.of(
                bar("2019-12-26", "90"),
                new DailyBar(
                        LocalDate.parse("2019-12-27"),
                        new BigDecimal("98"),
                        new BigDecimal("103"),
                        new BigDecimal("97"),
                        new BigDecimal("100"),
                        5000));

        var rows = OverseasBackfillRows.toDailies(
                "JAPAN", "7203", bars, LocalDate.of(2019, 12, 27), LocalDateTime.of(2026, 11, 19, 20, 0));

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getId().getTradeDate()).isEqualTo(LocalDate.of(2019, 12, 27));
        assertThat(rows.getFirst().getOpenPrice()).isEqualByComparingTo("98");
        assertThat(rows.getFirst().getHighPrice()).isEqualByComparingTo("103");
        assertThat(rows.getFirst().getLowPrice()).isEqualByComparingTo("97");
        assertThat(rows.getFirst().getVolume()).isEqualTo(5000);
    }

    @Test
    void 새_종목의_마지막_종가를_그날의_최근_시각_칸에도_넣는다() {
        // 일본은 15:30 종가 뒤에 15:35 칸이 남아, 그 칸에 없으면 다음 장의 5분 수집이 새 종목을 받지 않는다.
        givenLatestSnapshot(LocalDateTime.of(2026, 12, 25, 15, 35));

        OverseasBackfillRows.saveAtLatestSnapshot(quotes, List.of(closeRow()));

        OverseasStockQuote saved = savedRow();
        assertThat(saved.getId().getStockCode()).isEqualTo("7182");
        assertThat(saved.getId().getSnapshotTime()).isEqualTo(LocalDateTime.of(2026, 12, 25, 15, 35));
        assertThat(saved.getCurrentPrice()).isEqualByComparingTo("110");
        assertThat(saved.getLastPrice()).isEqualByComparingTo("100");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("10");
    }

    @Test
    void 최근_시각이_다음_날이면_변동_없음으로_넣는다() {
        givenLatestSnapshot(LocalDateTime.of(2026, 12, 28, 10, 0));

        OverseasBackfillRows.saveAtLatestSnapshot(quotes, List.of(closeRow()));

        OverseasStockQuote saved = savedRow();
        assertThat(saved.getLastPrice()).isEqualByComparingTo("110");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("0");
    }

    @Test
    void 최근_시각_칸에_이미_있는_종목은_덮어쓰지_않는다() {
        givenLatestSnapshot(LocalDateTime.of(2026, 12, 25, 15, 35));
        when(quotes.existsById(any())).thenReturn(true);

        OverseasBackfillRows.saveAtLatestSnapshot(quotes, List.of(closeRow()));

        verify(quotes, never()).save(any());
    }

    private void givenLatestSnapshot(LocalDateTime time) {
        BigDecimal price = new BigDecimal("1");
        when(quotes.findFirstByIdMarketOrderByIdSnapshotTimeDesc("JAPAN"))
                .thenReturn(Optional.of(OverseasStockQuote.create(
                        new OverseasStockQuoteId("JAPAN", "7203", time), price, price, BigDecimal.ZERO, price)));
    }

    private OverseasStockQuote savedRow() {
        ArgumentCaptor<OverseasStockQuote> saved = ArgumentCaptor.forClass(OverseasStockQuote.class);
        verify(quotes).save(saved.capture());
        return saved.getValue();
    }

    private static OverseasStockQuote closeRow() {
        return OverseasStockQuote.create(
                new OverseasStockQuoteId("JAPAN", "7182", LocalDateTime.of(2026, 12, 25, 15, 30)),
                new BigDecimal("110"),
                new BigDecimal("100"),
                new BigDecimal("10"),
                new BigDecimal("5000"));
    }
}
