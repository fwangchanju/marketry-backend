package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.DayPrice;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.IndexBar;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.PriceEvent;
import kr.co.marketry.domain.stock.collector.TaiwanStocks;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class TaiwanQuoteWriterTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 9);
    private static final IndexBar INDEX = new IndexBar(DAY, one(), one(), one(), one(), 1);

    private OverseasStockQuoteRepository quotes;
    private OverseasStockDailyRepository dailies;
    private MarketIndexDailyRepository indexes;
    private TaiwanQuoteWriter writer;

    @BeforeEach
    void setUp() {
        quotes = mock(OverseasStockQuoteRepository.class);
        dailies = mock(OverseasStockDailyRepository.class);
        TaiwanStocks stocks = mock(TaiwanStocks.class);
        when(stocks.all())
                .thenReturn(List.of(new TaiwanStocks.Stock(
                        "2330", TaiwanStocks.Listing.TWSE, "TSMC", "반도체", 100, "반도체", null, null, "TSMC")));
        indexes = mock(MarketIndexDailyRepository.class);
        writer = new TaiwanQuoteWriter(quotes, dailies, indexes, stocks);
    }

    @Test
    void 거래소_기준가로_등락률을_계산하고_시가총액은_직전_값에서_잇는다() {
        havePrevious("100.00", "50000");

        writer.save(INDEX, Map.of("2330", traded("99.00", "90.00")), List.of());

        OverseasStockQuote saved = savedQuote();
        assertThat(saved.getLastPrice()).isEqualByComparingTo("90");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("10");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("49500");
    }

    @Test
    void 분할한_날은_앞선_가격을_고치고_그날은_거래소_기준가와_비교한다() {
        OverseasStockQuote previous = havePrevious("100.00", "50000");
        OverseasStockDaily daily = OverseasStockDaily.create(
                "TAIWAN", "2330", DAY.minusDays(1), one(), one(), one(), new BigDecimal("100"), 10, DAY.atStartOfDay());
        when(quotes.findAllByIdMarketAndIdStockCode("TAIWAN", "2330")).thenReturn(List.of(previous));
        when(dailies.findAllByIdMarketAndIdStockCode("TAIWAN", "2330")).thenReturn(List.of(daily));

        writer.save(
                INDEX,
                Map.of("2330", traded("11.00", null)),
                List.of(new PriceEvent(DAY, "2330", new BigDecimal("10"), new BigDecimal("0.1"))));

        assertThat(previous.getCurrentPrice()).isEqualByComparingTo("10");
        assertThat(daily.getClosePrice()).isEqualByComparingTo("10");
        assertThat(daily.getVolume()).isEqualTo(100);
        assertThat(savedQuote().getChangeRate()).isEqualByComparingTo("10");
        // 기준일까지의 분할은 앞선 시가총액도 함께 고쳐 흐름이 이어진다.
        assertThat(previous.getTotalMarketValue()).isEqualByComparingTo("5000");
        assertThat(savedQuote().getTotalMarketValue()).isEqualByComparingTo("5500");
    }

    @Test
    void 거래가_없던_종목은_직전_값을_0퍼센트로_잇고_일봉은_남기지_않는다() {
        havePrevious("100.00", "50000");

        writer.save(INDEX, Map.of("2330", DayPrice.NOT_TRADED), List.of());

        assertThat(savedQuote().getCurrentPrice()).isEqualByComparingTo("100");
        assertThat(savedQuote().getChangeRate()).isEqualByComparingTo("0");
        verify(dailies).saveAll(List.of());
    }

    @Test
    void 직전_값이_없으면_주식_수로_시가총액을_계산한다() {
        writer.save(INDEX, Map.of("2330", traded("99.00", null)), List.of());

        assertThat(savedQuote().getChangeRate()).isEqualByComparingTo("0");
        assertThat(savedQuote().getTotalMarketValue()).isEqualByComparingTo("9900");
    }

    @Test
    void 이미_저장한_날은_다시_저장하지_않는다() {
        haveClose(DAY);

        assertThatThrownBy(() -> writer.save(INDEX, Map.of("2330", traded("1", null)), List.of()))
                .isInstanceOf(IllegalStateException.class);
        verify(quotes, never()).saveAll(any());
    }

    @Test
    void 종목_수가_모자라면_저장하지_않는다() {
        havePrevious("100.00", "50000");

        assertThatThrownBy(() -> writer.save(INDEX, Map.of("9999", traded("1", null)), List.of()))
                .isInstanceOf(IllegalStateException.class);
        verify(quotes, never()).saveAll(any());
    }

    @Test
    void 장중_시세가_쌓여_있어도_그날_종가를_저장하고_분할은_앞날에만_장중에는_기준가만_고친다() {
        OverseasStockQuote previous = havePrevious("100.00", "50000");
        OverseasStockQuote intraday = OverseasStockQuote.create(
                new OverseasStockQuoteId("TAIWAN", "2330", DAY.atTime(9, 5)),
                new BigDecimal("11.00"),
                new BigDecimal("100.00"),
                new BigDecimal("-89.00"),
                new BigDecimal("55000"));
        when(quotes.findAllByIdMarketAndIdStockCode("TAIWAN", "2330")).thenReturn(List.of(previous, intraday));
        when(quotes.findAllByIdMarketAndIdStockCodeAndIdSnapshotTimeAfter("TAIWAN", "2330", DAY.atStartOfDay()))
                .thenReturn(List.of(intraday));

        writer.save(
                INDEX,
                Map.of("2330", traded("11.00", null)),
                List.of(new PriceEvent(DAY, "2330", new BigDecimal("10"), new BigDecimal("0.1"))));

        assertThat(previous.getCurrentPrice()).isEqualByComparingTo("10");
        assertThat(intraday.getCurrentPrice()).isEqualByComparingTo("11");
        assertThat(intraday.getLastPrice()).isEqualByComparingTo("10");
        assertThat(intraday.getChangeRate()).isEqualByComparingTo("10");
        assertThat(savedQuote().getId().getSnapshotTime()).isEqualTo(DAY.atTime(13, 30));
    }

    @Test
    void 기준가를_모르는_종목은_그날_시세만_비우고_나머지_저장은_마친다() {
        havePrevious("100.00", "50000");

        writer.save(
                INDEX,
                Map.of("2330", traded("99.00", null)),
                List.of(new PriceEvent(DAY, "2330", null, BigDecimal.ONE)));

        verify(quotes).saveAll(List.of());
        verify(dailies).saveAll(argThat(rows -> rows.iterator().hasNext()));
        verify(indexes).save(any());
    }

    @Test
    void 배당락_목록에_기준가가_없어도_하루_시세에_있으면_그_값을_쓴다() {
        havePrevious("100.00", "50000");

        writer.save(
                INDEX,
                Map.of("2330", traded("99.00", "90.00")),
                List.of(new PriceEvent(DAY, "2330", null, BigDecimal.ONE)));

        assertThat(savedQuote().getChangeRate()).isEqualByComparingTo("10");
    }

    @Test
    void 배당_숫자를_모르면_앞_가격을_바꾸지_않고_저장을_멈춘다() {
        havePrevious("100.00", "50000");

        assertThatThrownBy(() -> writer.save(
                        INDEX,
                        Map.of("2330", traded("99.00", null)),
                        List.of(new PriceEvent(DAY, "2330", new BigDecimal("90"), null))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2330");
        verify(quotes, never()).findAllByIdMarketAndIdStockCode(any(), any());
        verify(quotes, never()).saveAll(any());
    }

    private void haveClose(LocalDate day) {
        when(indexes.findFirstByIdMarketOrderByIdTradeDateDesc("TAIEX"))
                .thenReturn(Optional.of(MarketIndexDaily.create(
                        "TAIEX", day, one(), one(), one(), one(), 1L, null, day.atStartOfDay())));
    }

    private OverseasStockQuote havePrevious(String close, String marketValue) {
        OverseasStockQuote previous = quote(DAY.minusDays(1), close, marketValue);
        haveClose(DAY.minusDays(1));
        when(quotes.findAllByIdMarketAndIdSnapshotTime(
                        "TAIWAN", previous.getId().getSnapshotTime()))
                .thenReturn(List.of(previous));
        return previous;
    }

    private static OverseasStockQuote quote(LocalDate day, String close, String marketValue) {
        return OverseasStockQuote.create(
                new OverseasStockQuoteId("TAIWAN", "2330", day.atTime(13, 30)),
                new BigDecimal(close),
                new BigDecimal(close),
                BigDecimal.ZERO,
                new BigDecimal(marketValue));
    }

    @SuppressWarnings("unchecked")
    private OverseasStockQuote savedQuote() {
        ArgumentCaptor<List<OverseasStockQuote>> captor = ArgumentCaptor.forClass(List.class);
        verify(quotes).saveAll(captor.capture());
        return captor.getValue().getFirst();
    }

    private static DayPrice traded(String close, String base) {
        BigDecimal price = new BigDecimal(close);
        return new DayPrice(price, price, price, price, base == null ? null : new BigDecimal(base), 1);
    }

    private static BigDecimal one() {
        return BigDecimal.ONE;
    }
}
