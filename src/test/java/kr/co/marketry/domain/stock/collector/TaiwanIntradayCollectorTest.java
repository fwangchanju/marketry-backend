package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.ExtendedQuote;
import kr.co.marketry.domain.stock.client.QuoteSource.PricePoint;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.PriceEvent;
import kr.co.marketry.domain.stock.dto.DayFlow;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.service.TaiwanQuoteWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TaiwanIntradayCollectorTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);
    private static final LocalDate PREVIOUS = LocalDate.of(2026, 12, 28);
    // 타이베이 09:37. 시세는 20분 늦어 09:17까지 와 있다.
    private static final Instant NOW = taipei(9, 37, 0);

    private final QuoteSource source = mock(QuoteSource.class);
    private final TaiwanStocks stocks = mock(TaiwanStocks.class);
    private final TaiwanPreviousClose previousClose = mock(TaiwanPreviousClose.class);
    private final TaiwanExchangeClient exchange = mock(TaiwanExchangeClient.class);
    private final TaiwanQuoteWriter writer = mock(TaiwanQuoteWriter.class);
    private final OverseasStockQuoteRepository quotes = mock(OverseasStockQuoteRepository.class);
    private final Map<String, List<PricePoint>> yahoo = new HashMap<>();
    private final List<OverseasStockQuote> saved = new ArrayList<>();
    private TaiwanIntradayCollector collector;

    @BeforeEach
    void setUp() {
        when(source.sourceName()).thenReturn("test");
        when(source.maxBatchSize()).thenReturn(20);
        when(source.fetchIntradayQuotes(any())).thenAnswer(call -> call.<List<Instrument>>getArgument(0).stream()
                .filter(instrument -> yahoo.containsKey(instrument.code()))
                .map(instrument ->
                        new ExtendedQuote(instrument.code(), BigDecimal.ONE, null, yahoo.get(instrument.code())))
                .toList());
        when(stocks.top())
                .thenReturn(
                        List.of(stock("2330", TaiwanStocks.Listing.TWSE), stock("6488", TaiwanStocks.Listing.TPEX)));
        BigDecimal one = BigDecimal.ONE;
        when(previousClose.of(TODAY))
                .thenReturn(MarketIndexDaily.create(
                        "TAIEX", PREVIOUS, one, one, one, one, 1L, null, PREVIOUS.atStartOfDay()));
        when(writer.lastSavedDay()).thenReturn(Optional.of(PREVIOUS));
        when(quotes.findAllByIdMarketAndIdSnapshotTime("TAIWAN", PREVIOUS.atTime(13, 30)))
                .thenReturn(List.of(
                        row("2330", PREVIOUS.atTime(13, 30), "1000", "100000"),
                        row("6488", PREVIOUS.atTime(13, 30), "532", "53200")));
        when(quotes.saveAll(any())).thenAnswer(call -> {
            call.<Iterable<OverseasStockQuote>>getArgument(0).forEach(saved::add);
            return List.of();
        });
        collector = new TaiwanIntradayCollector(
                QuoteSources.of(source), stocks, previousClose, exchange, writer, quotes, ignored -> {});
        yahoo.put(
                "2330",
                List.of(
                        point(9, 0, 0, "1010"),
                        point(9, 5, 0, "1020"),
                        point(9, 10, 0, "1030"),
                        point(9, 15, 0, "1040"),
                        point(9, 17, 0, "1041")));
        yahoo.put("6488", List.of(point(9, 5, 0, "540")));
    }

    @Test
    void 받은_값의_시각까지_끝난_칸을_모두_저장하고_거래가_드문_종목은_앞_값을_잇는다() {
        var result = collector.collect(NOW);

        assertThat(result.snapshotTime()).isEqualTo(TODAY.atTime(9, 15));
        assertThat(result.savedSlots()).isEqualTo(3);
        assertThat(saved).hasSize(6);
        assertThat(at("2330", 9, 5).getChangeRate()).isEqualByComparingTo("1");
        assertThat(at("2330", 9, 15).getCurrentPrice()).isEqualByComparingTo("1030");
        assertThat(at("2330", 9, 15).getTotalMarketValue()).isEqualByComparingTo("103000");
        // 첫 거래 전에는 전 거래일 종가 그대로 0%다.
        assertThat(at("6488", 9, 5).getChangeRate()).isEqualByComparingTo("0");
        assertThat(at("6488", 9, 15).getCurrentPrice()).isEqualByComparingTo("540");
        verify(source)
                .fetchIntradayQuotes(
                        List.of(Instrument.stock(Country.TW, "2330"), Instrument.otcStock(Country.TW, "6488")));
    }

    @Test
    void 배당락과_분할은_거래소_기준가로_등락률을_구한다() {
        when(exchange.fetchPriceEvents(TODAY, TODAY))
                .thenReturn(List.of(
                        new PriceEvent(TODAY, "6488", new BigDecimal("526"), BigDecimal.ONE),
                        new PriceEvent(TODAY, "2330", new BigDecimal("100"), new BigDecimal("0.1"))));
        yahoo.put("2330", List.of(point(9, 0, 0, "101"), point(9, 17, 0, "101")));

        collector.collect(NOW);
        collector.collect(NOW);

        assertThat(at("6488", 9, 15).getChangeRate()).isEqualByComparingTo("2.66");
        assertThat(at("2330", 9, 15).getChangeRate()).isEqualByComparingTo("1");
        assertThat(at("2330", 9, 15).getTotalMarketValue()).isEqualByComparingTo("101000");
        verify(exchange, times(1)).fetchPriceEvents(any(), any());
    }

    @Test
    void 저장한_칸은_마지막_칸만_다시_쓰고_빠진_칸은_채운다() {
        savedToday(row("2330", TODAY.atTime(9, 10), "1015", "1"));

        collector.collect(NOW);

        assertThat(saved.stream().map(quote -> quote.getId().getSnapshotTime()).distinct())
                .containsExactly(TODAY.atTime(9, 5), TODAY.atTime(9, 10), TODAY.atTime(9, 15));

        saved.clear();
        savedToday(row("2330", TODAY.atTime(9, 5), "1", "1"), row("2330", TODAY.atTime(9, 10), "1", "1"));
        collector.collect(NOW);
        assertThat(saved.stream().map(quote -> quote.getId().getSnapshotTime()).distinct())
                .containsExactly(TODAY.atTime(9, 10), TODAY.atTime(9, 15));
    }

    @Test
    void 마감_동시호가_값은_13시_30분_칸에_넣는다() {
        yahoo.put("2330", List.of(point(13, 20, 0, "1050"), point(13, 30, 0, "1060")));

        var result = collector.collect(taipei(13, 52, 0));

        assertThat(result.snapshotTime()).isEqualTo(TODAY.atTime(13, 30));
        assertThat(at("2330", 13, 25).getCurrentPrice()).isEqualByComparingTo("1050");
        assertThat(at("2330", 13, 30).getCurrentPrice()).isEqualByComparingTo("1060");
    }

    @Test
    void 거래소_종가를_저장한_뒤와_휴장일에는_저장하지_않는다() {
        yahoo.replaceAll((code, points) -> List.of(new PricePoint(NOW.minusSeconds(86_400), BigDecimal.TEN)));
        assertThat(collector.collect(NOW).reason()).contains("휴장");

        when(writer.lastSavedDay()).thenReturn(Optional.of(TODAY));
        assertThat(collector.collect(NOW).reason()).contains("이미");
        verify(quotes, never()).saveAll(any());
    }

    @Test
    void 받은_종목이_모자라면_저장하지_않고_실패로_알린다() {
        yahoo.remove("6488");

        assertThatThrownBy(() -> collector.collect(NOW)).hasMessageContaining("1/2");
        verify(quotes, never()).saveAll(any());
        verify(exchange, never()).fetchPriceEvents(eq(TODAY), any());
    }

    @Test
    void 오늘_한_번도_받지_못한_종목은_저장하지_않는다() {
        addOtherStocks();
        yahoo.remove("2330");

        collector.collect(NOW);

        assertThat(savedCodes()).hasSize(10).doesNotContain("2330");
    }

    @Test
    void 받았지만_아직_거래가_없는_종목은_0퍼센트로_저장한다() {
        yahoo.put("6488", List.of());

        collector.collect(NOW);

        assertThat(at("6488", 9, 15).getCurrentPrice()).isEqualByComparingTo("532");
        assertThat(at("6488", 9, 15).getChangeRate()).isEqualByComparingTo("0");
    }

    @Test
    void 앞서_받은_종목을_이번에_받지_못하면_첫_종목이_빠진_날에도_마지막_값을_잇는다() {
        addOtherStocks();
        yahoo.remove("6488");
        // 첫 종목(2330)은 앞 회차에 받지 못해 줄이 없다.
        savedToday(row("6488", TODAY.atTime(9, 10), "540", "54000"));

        collector.collect(NOW);

        assertThat(at("6488", 9, 15).getCurrentPrice()).isEqualByComparingTo("540");
        assertThat(at("2330", 9, 15).getCurrentPrice()).isEqualByComparingTo("1030");
    }

    @Test
    void 기준가를_모르는_종목만_빼고_나머지는_저장한다() {
        when(exchange.fetchPriceEvents(TODAY, TODAY))
                .thenReturn(List.of(
                        new PriceEvent(TODAY, "6488", null, BigDecimal.ONE),
                        new PriceEvent(TODAY, "2330", new BigDecimal("1000"), BigDecimal.ONE)));

        collector.collect(NOW);
        collector.collect(NOW);

        assertThat(savedCodes()).containsExactly("2330");
    }

    @Test
    void 배당_숫자를_모르는_종목만_빼고_나머지는_저장한다() {
        when(exchange.fetchPriceEvents(TODAY, TODAY))
                .thenReturn(List.of(new PriceEvent(TODAY, "6488", new BigDecimal("526"), null)));

        collector.collect(NOW);

        assertThat(savedCodes()).containsExactly("2330");
    }

    /** 한 종목이 빠져도 받은 비율이 90%를 넘도록 종목 아홉 개를 더한다. */
    private void addOtherStocks() {
        List<TaiwanStocks.Stock> allStocks = new ArrayList<>(stocks.top());
        List<OverseasStockQuote> closes =
                new ArrayList<>(quotes.findAllByIdMarketAndIdSnapshotTime("TAIWAN", PREVIOUS.atTime(13, 30)));
        for (int code = 1001; code <= 1009; code++) {
            String stockCode = String.valueOf(code);
            allStocks.add(stock(stockCode, TaiwanStocks.Listing.TWSE));
            closes.add(row(stockCode, PREVIOUS.atTime(13, 30), "100", "10000"));
            yahoo.put(stockCode, List.of(point(9, 0, 0, "101"), point(9, 17, 0, "102")));
        }
        when(stocks.top()).thenReturn(allStocks);
        when(quotes.findAllByIdMarketAndIdSnapshotTime("TAIWAN", PREVIOUS.atTime(13, 30)))
                .thenReturn(closes);
    }

    /** 오늘 이미 저장한 줄. */
    private void savedToday(OverseasStockQuote... rows) {
        when(quotes.findFlowPoints("TAIWAN", TODAY.atStartOfDay(), TODAY.atTime(13, 30)))
                .thenReturn(List.of(rows).stream()
                        .map(quote -> new DayFlow.Point(
                                quote.getId().getStockCode(), quote.getId().getSnapshotTime(), quote.getChangeRate()))
                        .toList());
        for (OverseasStockQuote quote : rows) {
            when(quotes.findAllByIdMarketAndIdSnapshotTime(
                            "TAIWAN", quote.getId().getSnapshotTime()))
                    .thenReturn(List.of(quote));
        }
    }

    private List<String> savedCodes() {
        return saved.stream()
                .map(quote -> quote.getId().getStockCode())
                .distinct()
                .toList();
    }

    private OverseasStockQuote at(String code, int hour, int minute) {
        return saved.stream()
                .filter(quote -> quote.getId().getStockCode().equals(code)
                        && quote.getId().getSnapshotTime().equals(TODAY.atTime(hour, minute)))
                .findFirst()
                .orElseThrow();
    }

    private static TaiwanStocks.Stock stock(String code, TaiwanStocks.Listing listing) {
        return new TaiwanStocks.Stock(code, listing, code, "반도체", 100, "반도체", null, null, code);
    }

    private static OverseasStockQuote row(String code, LocalDateTime time, String price, String value) {
        return OverseasStockQuote.create(
                new OverseasStockQuoteId("TAIWAN", code, time),
                new BigDecimal(price),
                new BigDecimal(price),
                BigDecimal.ZERO,
                new BigDecimal(value));
    }

    private static PricePoint point(int hour, int minute, int second, String price) {
        return new PricePoint(taipei(hour, minute, second), new BigDecimal(price));
    }

    private static Instant taipei(int hour, int minute, int second) {
        return TODAY.atTime(hour, minute, second)
                .atZone(ZoneId.of("Asia/Taipei"))
                .toInstant();
    }
}
