package kr.co.marketry.domain.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.entity.StockDailyPrice;
import kr.co.marketry.domain.stock.enums.ExchangeType;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.repository.SectorPriceSnapshotRepository;
import kr.co.marketry.domain.stock.repository.StockDailyPriceRepository;
import kr.co.marketry.domain.stock.service.PriceAdjustmentService;
import kr.co.marketry.domain.view.dto.StockDailyCandle;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class StockChartQueryServiceTest {

    private final StockDailyPriceRepository repository = mock(StockDailyPriceRepository.class);
    private final OverseasStockDailyRepository overseasRepository = mock(OverseasStockDailyRepository.class);
    private final SectorPriceSnapshotRepository snapshotRepository = mock(SectorPriceSnapshotRepository.class);
    private final OverseasStockQuoteRepository quoteRepository = mock(OverseasStockQuoteRepository.class);
    private final PriceAdjustmentService adjustments = mock(PriceAdjustmentService.class);
    private final StockChartQueryService service = new StockChartQueryService(
            repository, overseasRepository, snapshotRepository, quoteRepository, adjustments);

    private static StockChartQueryService.IntradayPrice at(String time, String price) {
        return new StockChartQueryService.IntradayPrice(LocalDateTime.parse(time), new BigDecimal(price));
    }

    private static StockDailyCandle candle(String date, String close) {
        BigDecimal value = new BigDecimal(close);
        return new StockDailyCandle(LocalDate.parse(date), value, value, value, value, 100);
    }

    @Test
    void 일봉이_아직_없는_최근_거래일은_정규장_5분_시세로_임시_봉을_붙인다() {
        List<StockDailyCandle> result = StockChartQueryService.withProvisional(
                List.of(candle("2026-11-19", "100")),
                List.of(
                        at("2026-11-20T08:30", "999"), // 정규장 전(NXT) 값은 쓰지 않는다
                        at("2026-11-20T09:00", "101"),
                        at("2026-11-20T10:00", "108"),
                        at("2026-11-20T11:00", "97"),
                        at("2026-11-20T12:00", "103"),
                        at("2026-11-20T16:00", "1")), // 장 마감 뒤 값도 쓰지 않는다
                LocalTime.of(9, 0));

        StockDailyCandle today = result.get(result.size() - 1);
        assertThat(result).hasSize(2);
        assertThat(today.date()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(today.provisional()).isTrue();
        assertThat(today.open()).isEqualByComparingTo("101");
        assertThat(today.high()).isEqualByComparingTo("108");
        assertThat(today.low()).isEqualByComparingTo("97");
        assertThat(today.close()).isEqualByComparingTo("103");
        assertThat(today.volume()).isZero();
    }

    @Test
    void 미국_프리마켓에는_전일_종가_높이로_오늘_칸을_붙인다() {
        List<StockDailyCandle> candles = List.of(candle("2026-12-29", "90"), candle("2026-12-30", "100"));
        LocalTime open = LocalTime.of(9, 30);

        StockDailyCandle today = StockChartQueryService.withAwaitingOpen(
                        candles, List.of(at("2026-12-30T16:00", "100"), at("2026-12-31T04:05", "123")), open)
                .getLast();
        assertThat(today.date()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(today.awaitingOpen()).isTrue();
        assertThat(today.provisional()).isTrue();
        assertThat(List.of(today.open(), today.high(), today.low(), today.close()))
                .allSatisfy(price -> assertThat(price).isEqualByComparingTo("100"));

        // 정규장이 열렸거나, 오늘 시세가 없거나(휴장일), 오늘 봉이 이미 있으면 붙이지 않는다.
        assertThat(StockChartQueryService.withAwaitingOpen(candles, List.of(at("2026-12-31T09:30", "101")), open))
                .isEqualTo(candles);
        assertThat(StockChartQueryService.withAwaitingOpen(candles, List.of(at("2026-12-30T19:55", "101")), open))
                .isEqualTo(candles);
        assertThat(StockChartQueryService.withAwaitingOpen(candles, List.of(at("2026-12-30T04:05", "101")), open))
                .isEqualTo(candles);
        assertThat(StockChartQueryService.withAwaitingOpen(candles, List.of(), open))
                .isEqualTo(candles);
    }

    @Test
    void 일본은_9시_20분에_도착한_9시_시세를_임시_봉_시가로_쓴다() {
        when(overseasRepository.findByIdMarketAndIdStockCodeAndIdTradeDateGreaterThanEqualOrderByIdTradeDateAsc(
                        eq("JAPAN"), eq("7203"), any()))
                .thenReturn(List.of(OverseasStockDaily.create(
                        "JAPAN",
                        "7203",
                        LocalDate.of(2026, 11, 19),
                        new BigDecimal("3378"),
                        new BigDecimal("3378"),
                        new BigDecimal("3378"),
                        new BigDecimal("3378"),
                        100,
                        LocalDateTime.of(2026, 11, 19, 20, 0))));
        when(quoteRepository.findAllByIdMarketAndIdStockCodeAndIdSnapshotTimeAfter(eq("JAPAN"), eq("7203"), any()))
                .thenReturn(List.of(
                        OverseasStockQuote.create(
                                new OverseasStockQuoteId("JAPAN", "7203", LocalDateTime.of(2026, 11, 20, 9, 0)),
                                new BigDecimal("3350"),
                                new BigDecimal("3350"),
                                BigDecimal.ZERO,
                                BigDecimal.ZERO),
                        OverseasStockQuote.create(
                                new OverseasStockQuoteId("JAPAN", "7203", LocalDateTime.of(2026, 11, 20, 10, 0)),
                                new BigDecimal("3310"),
                                new BigDecimal("3310"),
                                BigDecimal.ZERO,
                                BigDecimal.ZERO)));

        List<StockDailyCandle> candles = service.getJapanDailyCandles("7203", 30);

        StockDailyCandle today = candles.get(candles.size() - 1);
        assertThat(today.date()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(today.open()).isEqualByComparingTo("3350");
        assertThat(today.provisional()).isTrue();
    }

    @Test
    void 그날_일봉이_이미_있으면_임시_봉을_붙이지_않는다() {
        List<StockDailyCandle> result = StockChartQueryService.withProvisional(
                List.of(candle("2026-11-20", "100")), List.of(at("2026-11-20T10:00", "101")), LocalTime.of(9, 0));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).provisional()).isFalse();
    }

    @Test
    void 정규장_5분_시세가_없으면_일봉만_준다() {
        List<StockDailyCandle> candles = List.of(candle("2026-11-19", "100"));

        assertThat(StockChartQueryService.withProvisional(
                        candles, List.of(at("2026-11-20T18:00", "101")), LocalTime.of(9, 0)))
                .isEqualTo(candles);
    }

    private static StockDailyPrice price(String date, String open, String high, String low, String close, long volume) {
        return StockDailyPrice.create(
                "005930",
                ExchangeType.KRX,
                LocalDate.parse(date),
                new BigDecimal(open),
                new BigDecimal(high),
                new BigDecimal(low),
                new BigDecimal(close),
                volume,
                LocalDateTime.of(2026, 11, 19, 20, 0));
    }

    @Test
    void 일봉을_날짜_순서_그대로_캔들로_바꾼다() {
        when(repository.findByStockCodeAndExchangeTypeAndTradeDateGreaterThanEqualOrderByTradeDateAsc(
                        eq("005930"), eq(ExchangeType.KRX), any()))
                .thenReturn(List.of(
                        price("2026-11-17", "190000", "195000", "189000", "194000", 1000),
                        price("2026-11-18", "194000", "198000", "193000", "197000", 2000)));

        List<StockDailyCandle> candles = service.getDailyCandles("005930", 30);

        assertThat(candles)
                .extracting(StockDailyCandle::date)
                .containsExactly(LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 18));
        assertThat(candles.get(1).close()).isEqualByComparingTo("197000");
        assertThat(candles.get(1).volume()).isEqualTo(2000);
    }

    @Test
    void 거래정지일처럼_종가가_0인_일봉은_뺀다() {
        when(repository.findByStockCodeAndExchangeTypeAndTradeDateGreaterThanEqualOrderByTradeDateAsc(
                        eq("005930"), eq(ExchangeType.KRX), any()))
                .thenReturn(List.of(
                        price("2026-11-17", "0", "0", "0", "0", 0),
                        price("2026-11-18", "194000", "198000", "193000", "197000", 2000)));

        assertThat(service.getDailyCandles("005930", 30)).hasSize(1);
    }

    @Test
    void 조회_기간은_요청한_일수만큼_오늘에서_거슬러_올라가고_최대치를_넘지_않는다() {
        LocalDate today = LocalDate.now(Zone.KST.zoneId());
        ArgumentCaptor<LocalDate> startDate = ArgumentCaptor.forClass(LocalDate.class);

        service.getDailyCandles("005930", 30);
        service.getDailyCandles("005930", 100_000);

        verify(repository, org.mockito.Mockito.times(2))
                .findByStockCodeAndExchangeTypeAndTradeDateGreaterThanEqualOrderByTradeDateAsc(
                        eq("005930"), eq(ExchangeType.KRX), startDate.capture());
        assertThat(startDate.getAllValues().get(0)).isEqualTo(today.minusDays(30));
        assertThat(startDate.getAllValues().get(1)).isEqualTo(today.minusDays(StockChartQueryService.MAX_DAYS));
    }

    @Test
    void 일본_일봉은_일본_시장_코드로_조회해_날짜_순서_그대로_캔들로_바꾼다() {
        when(overseasRepository.findByIdMarketAndIdStockCodeAndIdTradeDateGreaterThanEqualOrderByIdTradeDateAsc(
                        eq("JAPAN"), eq("7203"), any()))
                .thenReturn(List.of(OverseasStockDaily.create(
                        "JAPAN",
                        "7203",
                        LocalDate.of(2026, 11, 18),
                        new BigDecimal("3400"),
                        new BigDecimal("3437"),
                        new BigDecimal("3352"),
                        new BigDecimal("3378"),
                        19040000,
                        LocalDateTime.of(2026, 11, 19, 20, 0))));

        List<StockDailyCandle> candles = service.getJapanDailyCandles("7203", 30);

        assertThat(candles).hasSize(1);
        assertThat(candles.getFirst().date()).isEqualTo(LocalDate.of(2026, 11, 18));
        assertThat(candles.getFirst().high()).isEqualByComparingTo("3437");
        assertThat(candles.getFirst().volume()).isEqualTo(19040000);
    }

    @Test
    void 미국_일봉은_미국_시장_코드로_조회한다() {
        when(overseasRepository.findByIdMarketAndIdStockCodeAndIdTradeDateGreaterThanEqualOrderByIdTradeDateAsc(
                        eq("USA"), eq("AAPL"), any()))
                .thenReturn(List.of(OverseasStockDaily.create(
                        "USA",
                        "AAPL",
                        LocalDate.of(2026, 11, 18),
                        new BigDecimal("351.94"),
                        new BigDecimal("356.42"),
                        new BigDecimal("351.47"),
                        new BigDecimal("352.45"),
                        34210000,
                        LocalDateTime.of(2026, 11, 19, 20, 0))));

        List<StockDailyCandle> candles = service.getUsaDailyCandles("AAPL", 30);

        assertThat(candles).hasSize(1);
        assertThat(candles.getFirst().close()).isEqualByComparingTo("352.45");
        verify(overseasRepository, org.mockito.Mockito.never())
                .findByIdMarketAndIdStockCodeAndIdTradeDateGreaterThanEqualOrderByIdTradeDateAsc(
                        eq("JAPAN"), any(), any());
    }

    @Test
    void 분할_앞의_가격은_비율만큼_낮추고_거래량은_늘린다() {
        when(repository.findByStockCodeAndExchangeTypeAndTradeDateGreaterThanEqualOrderByTradeDateAsc(
                        eq("005930"), eq(ExchangeType.KRX), any()))
                .thenReturn(List.of(
                        price("2026-04-07", "820000", "821000", "767000", "788000", 122309),
                        price("2026-04-13", "171200", "188300", "171200", "179200", 2572650)));
        when(adjustments.eventsOf("005930"))
                .thenReturn(
                        List.of(new PriceAdjustmentService.Event(LocalDate.of(2026, 4, 13), new BigDecimal("0.2"))));

        List<StockDailyCandle> candles = service.getDailyCandles("005930", 365);

        assertThat(candles.getFirst().close()).isEqualByComparingTo("157600");
        assertThat(candles.getFirst().high()).isEqualByComparingTo("164200");
        assertThat(candles.getFirst().volume()).isEqualTo(611545);
        assertThat(candles.getLast().close()).isEqualByComparingTo("179200");
        assertThat(candles.getLast().volume()).isEqualTo(2572650);
    }

    @Test
    void 분할이_여러_번이면_비율을_이어서_곱한다() {
        List<StockDailyCandle> candles = StockChartQueryService.adjustForSplits(
                List.of(candle("2026-01-02", "1000"), candle("2026-02-02", "500"), candle("2026-03-02", "100")),
                List.of(
                        new PriceAdjustmentService.Event(LocalDate.of(2026, 2, 2), new BigDecimal("0.5")),
                        new PriceAdjustmentService.Event(LocalDate.of(2026, 3, 2), new BigDecimal("0.2"))));

        assertThat(candles).extracting(candle -> candle.close().intValueExact()).containsExactly(100, 100, 100);
    }

    private static kr.co.marketry.domain.stock.entity.SectorPriceSnapshot snapshot(String price, String change) {
        return kr.co.marketry.domain.stock.entity.SectorPriceSnapshot.create(
                kr.co.marketry.common.enums.Market.KOSPI,
                LocalDateTime.of(2026, 4, 13, 10, 0),
                "010120",
                ExchangeType.SOR,
                "LS ELECTRIC",
                new BigDecimal(price),
                new BigDecimal(change),
                BigDecimal.ZERO);
    }

    @Test
    void 분할_당일_장중에는_5분_시세의_기준가로_앞의_봉을_맞춘다() {
        List<StockDailyCandle> before = List.of(candle("2026-04-10", "788000"));

        assertThat(StockChartQueryService.adjustForTodaySplit(before, snapshot("179200", "21600"))
                        .getFirst()
                        .close())
                .isEqualByComparingTo("157600");
        assertThat(StockChartQueryService.adjustForTodaySplit(before, snapshot("800000", "12000")))
                .isEqualTo(before);
    }

    private static OverseasStockQuote usaQuote(String time, String price) {
        return OverseasStockQuote.create(
                new OverseasStockQuoteId("USA", "AAPL", LocalDateTime.parse(time)),
                new BigDecimal(price),
                new BigDecimal("332.67"),
                BigDecimal.ZERO,
                BigDecimal.ONE);
    }

    private void givenUsaDaily(String date) {
        BigDecimal close = new BigDecimal("332.67");
        when(overseasRepository.findByIdMarketAndIdStockCodeAndIdTradeDateGreaterThanEqualOrderByIdTradeDateAsc(
                        eq("USA"), eq("AAPL"), any()))
                .thenReturn(List.of(OverseasStockDaily.create(
                        "USA",
                        "AAPL",
                        LocalDate.parse(date),
                        close,
                        close,
                        close,
                        close,
                        100,
                        LocalDateTime.of(2026, 12, 15, 6, 30))));
    }

    private void givenUsaQuotes(OverseasStockQuote... quotes) {
        when(quoteRepository.findAllByIdMarketAndIdStockCodeAndIdSnapshotTimeAfter(eq("USA"), eq("AAPL"), any()))
                .thenReturn(List.of(quotes));
    }

    @Test
    void 미국은_일봉이_저장되기_전_정규장_5분_시세로_임시_봉을_붙인다() {
        givenUsaDaily("2026-12-14");
        givenUsaQuotes(
                usaQuote("2026-12-15T09:25", "999"), // 프리마켓 값은 쓰지 않는다
                usaQuote("2026-12-15T09:30", "332"),
                usaQuote("2026-12-15T11:00", "334"),
                usaQuote("2026-12-15T15:35", "327"), // 한국·일본 마감(15:30) 뒤도 미국은 정규장이다
                usaQuote("2026-12-15T16:00", "328"),
                usaQuote("2026-12-15T16:05", "1")); // 애프터마켓 값은 쓰지 않는다

        List<StockDailyCandle> candles = service.getUsaDailyCandles("AAPL", 30);

        StockDailyCandle today = candles.getLast();
        assertThat(candles).hasSize(2);
        assertThat(today.date()).isEqualTo(LocalDate.of(2026, 12, 15));
        assertThat(today.provisional()).isTrue();
        assertThat(today.open()).isEqualByComparingTo("332");
        assertThat(today.high()).isEqualByComparingTo("334");
        assertThat(today.low()).isEqualByComparingTo("327");
        assertThat(today.close()).isEqualByComparingTo("328");
        assertThat(today.volume()).isZero();
    }

    @Test
    void 미국은_그날_일봉이_있으면_임시_봉을_붙이지_않는다() {
        givenUsaDaily("2026-12-15");
        givenUsaQuotes(usaQuote("2026-12-15T10:00", "330"), usaQuote("2026-12-15T17:00", "335"));

        List<StockDailyCandle> candles = service.getUsaDailyCandles("AAPL", 30);

        assertThat(candles).hasSize(1);
        assertThat(candles.getLast().provisional()).isFalse();
    }

    @Test
    void 미국_프리마켓에는_프리마켓_가격이_아니라_전일_종가로_오늘_칸을_붙인다() {
        givenUsaDaily("2026-12-15");
        givenUsaQuotes(usaQuote("2026-12-15T10:00", "330"), usaQuote("2026-12-16T08:00", "335"));

        List<StockDailyCandle> candles = service.getUsaDailyCandles("AAPL", 30);

        assertThat(candles).hasSize(2);
        assertThat(candles.getLast().date()).isEqualTo(LocalDate.of(2026, 12, 16));
        assertThat(candles.getLast().awaitingOpen()).isTrue();
        assertThat(candles.getLast().close())
                .isEqualByComparingTo(candles.getFirst().close());
    }

    @Test
    void 일본_장중_일봉은_종가_확인_전까지_임시_봉으로_표시한다() {
        var today = java.time.LocalDate.of(2026, 11, 26);
        var candles = List.of(
                new StockDailyCandle(
                        today.minusDays(1),
                        java.math.BigDecimal.ONE,
                        java.math.BigDecimal.TEN,
                        java.math.BigDecimal.ONE,
                        java.math.BigDecimal.TEN,
                        5),
                new StockDailyCandle(
                        today,
                        new java.math.BigDecimal("7209"),
                        new java.math.BigDecimal("7895"),
                        new java.math.BigDecimal("7207"),
                        new java.math.BigDecimal("7749"),
                        33225600));
        var quote = kr.co.marketry.domain.stock.entity.OverseasStockQuote.create(
                new kr.co.marketry.domain.stock.entity.OverseasStockQuoteId("JAPAN", "285A", today.atTime(9, 5)),
                new java.math.BigDecimal("7333"),
                new java.math.BigDecimal("6895"),
                new java.math.BigDecimal("6.35"),
                java.math.BigDecimal.ONE);

        List<StockDailyCandle> intraday = StockChartQueryService.markIntradayCandle(candles, List.of(quote));
        assertThat(intraday.getLast().provisional()).isTrue();
        assertThat(intraday.getLast().open()).isEqualByComparingTo("7209");
        assertThat(intraday.getLast().volume()).isEqualTo(33225600);
        assertThat(intraday.getFirst().provisional()).isFalse();

        quote.markCloseVerified();
        assertThat(StockChartQueryService.markIntradayCandle(candles, List.of(quote))
                        .getLast()
                        .provisional())
                .isFalse();
    }
}
