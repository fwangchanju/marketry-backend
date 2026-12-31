package kr.co.marketry.domain.stock.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.dto.YahooChartResponse;
import kr.co.marketry.domain.stock.dto.YahooDailyResponse;
import kr.co.marketry.domain.stock.dto.YahooSessionResponse;
import kr.co.marketry.domain.stock.dto.YahooSparkResponse;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

class YahooFinanceQuoteClientTest {

    @Test
    void 응답의_가격과_전일_종가와_체결_시각을_읽는다() {
        YahooFinanceQuoteClient.Quote quote = YahooFinanceQuoteClient.toQuote(
                "7203", response(new YahooChartResponse.Meta(3338.0, 3533.0, 1793946600L)));

        assertThat(quote.currentPrice()).isEqualByComparingTo("3338");
        assertThat(quote.previousClose()).isEqualByComparingTo("3533");
        assertThat(quote.marketTime()).isEqualTo(Instant.ofEpochSecond(1793946600L));
    }

    @Test
    void 시세가_없거나_0이면_예외를_던진다() {
        assertThatThrownBy(() -> YahooFinanceQuoteClient.toQuote("7203", null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> YahooFinanceQuoteClient.toQuote(
                        "7203", new YahooChartResponse(new YahooChartResponse.Chart(List.of()))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> YahooFinanceQuoteClient.toQuote(
                        "7203", response(new YahooChartResponse.Meta(null, 3533.0, 1793946600L))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> YahooFinanceQuoteClient.toQuote(
                        "7203", response(new YahooChartResponse.Meta(0.0, 3533.0, 1793946600L))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 응답의_오늘_일봉을_시가_고가_저가_거래량으로_준다() {
        var bar = new YahooChartResponse.Bar(List.of(7209.0), List.of(7895.0), List.of(7207.0), List.of(33225600L));
        var response = new YahooChartResponse(new YahooChartResponse.Chart(List.of(new YahooChartResponse.Result(
                new YahooChartResponse.Meta(7749.0, 6895.0, 1795653266L),
                new YahooChartResponse.Indicators(List.of(bar))))));

        var quote = YahooFinanceQuoteClient.toQuote("285A", response);

        assertThat(quote.today())
                .isEqualTo(new YahooFinanceQuoteClient.TodayBar(
                        new java.math.BigDecimal("7209.0"),
                        new java.math.BigDecimal("7895.0"),
                        new java.math.BigDecimal("7207.0"),
                        33225600L));
        // 일봉 값이 비면 시세만 쓴다.
        var empty = new YahooChartResponse.Bar(
                java.util.Arrays.asList((Double) null), List.of(7895.0), List.of(7207.0), List.of(1L));
        assertThat(YahooFinanceQuoteClient.toQuote(
                                "285A",
                                new YahooChartResponse(
                                        new YahooChartResponse.Chart(List.of(new YahooChartResponse.Result(
                                                new YahooChartResponse.Meta(7749.0, 6895.0, 1795653266L),
                                                new YahooChartResponse.Indicators(List.of(empty)))))))
                        .today())
                .isNull();
    }

    private static YahooChartResponse response(YahooChartResponse.Meta meta) {
        return new YahooChartResponse(new YahooChartResponse.Chart(List.of(new YahooChartResponse.Result(meta, null))));
    }

    @Test
    void 시가총액은_가장_최근_값을_쓴다() {
        var body = java.util.Map.<String, Object>of(
                "timeseries",
                java.util.Map.of(
                        "result",
                        java.util.List.of(java.util.Map.of(
                                "trailingMarketCap",
                                java.util.List.of(
                                        java.util.Map.of(
                                                "asOfDate",
                                                "2026-07-31",
                                                "reportedValue",
                                                java.util.Map.of("raw", 100)),
                                        java.util.Map.of(
                                                "asOfDate",
                                                "2026-11-06",
                                                "reportedValue",
                                                java.util.Map.of("raw", 200)))))));

        var value = YahooFinanceQuoteClient.latestPoint("7203", body, "trailingMarketCap");

        org.assertj.core.api.Assertions.assertThat(value.date()).isEqualTo(java.time.LocalDate.of(2026, 11, 6));
        org.assertj.core.api.Assertions.assertThat(value.value()).isEqualByComparingTo("200");
    }

    @Test
    void 시가총액_기록이_비면_같은_응답의_주식_수를_읽는다() {
        // 2026-12 야후가 trailingMarketCap을 비워 주고 주식 수만 준다(LNG).
        var body = java.util.Map.<String, Object>of(
                "timeseries",
                java.util.Map.of(
                        "result",
                        java.util.List.of(
                                java.util.Map.of("meta", java.util.Map.of()),
                                java.util.Map.of(
                                        "quarterlyOrdinarySharesNumber",
                                        java.util.List.of(
                                                java.util.Map.of(
                                                        "asOfDate",
                                                        "2026-06-30",
                                                        "reportedValue",
                                                        java.util.Map.of("raw", 210)),
                                                java.util.Map.of(
                                                        "asOfDate",
                                                        "2026-09-30",
                                                        "reportedValue",
                                                        java.util.Map.of("raw", 205)))))));

        assertThat(YahooFinanceQuoteClient.latestPoint("LNG", body, "trailingMarketCap"))
                .isNull();
        var shares = YahooFinanceQuoteClient.latestPoint("LNG", body, "quarterlyOrdinarySharesNumber");
        assertThat(shares.date()).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThat(shares.value()).isEqualByComparingTo("205");
    }

    @Test
    void 주식_수_날짜가_휴장일이면_앞_거래일_종가를_곱한다() {
        var shares = new QuoteSource.MarketValue(LocalDate.of(2026, 3, 29), new BigDecimal("100"));
        var bars = List.of(
                bar(LocalDate.of(2026, 3, 26), "9"),
                bar(LocalDate.of(2026, 3, 27), "10"),
                bar(LocalDate.of(2026, 3, 30), "11"));

        var value = YahooFinanceQuoteClient.marketValueFromShares(Instrument.stock(Country.US, "LNG"), shares, bars);

        assertThat(value.date()).isEqualTo(LocalDate.of(2026, 3, 27));
        assertThat(value.value()).isEqualByComparingTo("1000");
    }

    @Test
    void 주식_수_날짜_뒤에_상장한_종목은_상장_첫_종가로_시가총액을_낸다() {
        // 2026-11-19 상장한 ANT의 최근 주식 수는 상장 전인 09-30 기록이다.
        var shares = new QuoteSource.MarketValue(LocalDate.of(2026, 9, 30), new BigDecimal("100"));
        var bars = List.of(bar(LocalDate.of(2026, 11, 19), "97"), bar(LocalDate.of(2026, 11, 20), "89"));

        var value = YahooFinanceQuoteClient.marketValueFromShares(Instrument.stock(Country.US, "ANT"), shares, bars);

        assertThat(value.date()).isEqualTo(LocalDate.of(2026, 11, 19));
        assertThat(value.value()).isEqualByComparingTo("9700");
    }

    @Test
    void 예탁증서는_본국_주식_수를_비율로_나눠_시가총액을_낸다() {
        // 야후 주식 수는 대만 본주 기준이고 미국의 TSM 1주는 본주 5주다. 나누지 않으면 시가총액이 5배로 나온다.
        var shares = new QuoteSource.MarketValue(LocalDate.of(2026, 9, 30), new BigDecimal("1000"));
        var bars = List.of(bar(LocalDate.of(2026, 9, 30), "300"));

        var value = YahooFinanceQuoteClient.marketValueFromShares(
                Instrument.stock(Country.US, "TSM", new BigDecimal("5")), shares, bars);

        assertThat(value.value()).isEqualByComparingTo("60000");
    }

    private static QuoteSource.DailyBar bar(LocalDate date, String close) {
        var price = new BigDecimal(close);
        return new QuoteSource.DailyBar(date, price, price, price, price, 0);
    }

    @Test
    void 지수의_최신_봉_날짜와_정규장_종료_시각을_읽는다() {
        // 2026-11-12 09:30 ET 봉(14:30Z), 정규장 종료 16:00 ET(21:00Z)
        long barTime = Instant.parse("2026-11-12T14:30:00Z").getEpochSecond();
        long end = Instant.parse("2026-11-12T21:00:00Z").getEpochSecond();

        YahooFinanceQuoteClient.IndexSession session =
                YahooFinanceQuoteClient.toIndexSession("^GSPC", sessionResponse(List.of(barTime), end));

        assertThat(session.latestBarDate()).isEqualTo(LocalDate.of(2026, 11, 12));
        assertThat(session.regularEnd()).isEqualTo(Instant.ofEpochSecond(end));
    }

    @Test
    void 미국_정규장_시작_봉의_날짜는_미국_거래일과_같다() {
        // 겨울(09:30 EST = 23:30 KST)과 여름(09:30 EDT = 22:30 KST) 모두 한국 달력 날짜가 같다.
        long winter = Instant.parse("2026-11-12T14:30:00Z").getEpochSecond();
        long summer = Instant.parse("2026-07-15T13:30:00Z").getEpochSecond();

        assertThat(YahooFinanceQuoteClient.toIndexSession("^GSPC", sessionResponse(List.of(winter), winter))
                        .latestBarDate())
                .isEqualTo(LocalDate.of(2026, 11, 12));
        assertThat(YahooFinanceQuoteClient.toIndexSession("^GSPC", sessionResponse(List.of(summer), summer))
                        .latestBarDate())
                .isEqualTo(LocalDate.of(2026, 7, 15));
    }

    @Test
    void 장_시간이_없는_응답은_예외를_던진다() {
        assertThatThrownBy(() -> YahooFinanceQuoteClient.toIndexSession("^GSPC", null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> YahooFinanceQuoteClient.toIndexSession("^GSPC", sessionResponse(List.of(), 1L)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> YahooFinanceQuoteClient.toIndexSession(
                        "^GSPC",
                        new YahooSessionResponse(new YahooSessionResponse.Chart(
                                List.of(new YahooSessionResponse.Result(null, List.of(1L)))))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 분할_정보를_분할일_봉에_붙이고_없으면_비운다() throws Exception {
        YahooDailyResponse response =
                new com.fasterxml.jackson.databind.ObjectMapper().readValue("""
                {"chart":{"result":[{"meta":{"exchangeTimezoneName":"Asia/Tokyo"},
                "timestamp":[1798416000,1798502400],
                "events":{"splits":{"1798502400":{"date":1798502400,"numerator":5.0,"denominator":1.0,"splitRatio":"5:1"}}},
                "indicators":{"quote":[{"open":[4100,4050],"high":[4100,4060],"low":[4080,4010],
                "close":[4085,4031],"volume":[10,20]}]}}]}}
                """, YahooDailyResponse.class);

        List<YahooFinanceQuoteClient.DailyBar> bars = YahooFinanceQuoteClient.toDailyBars("6856.T", response);

        assertThat(bars.getFirst().split()).isNull();
        assertThat(bars.getLast().split().date()).isEqualTo(LocalDate.of(2026, 12, 29));
        assertThat(bars.getLast().split().priceFactor()).isEqualByComparingTo("0.2");
    }

    @Test
    void 시가_고가_저가가_비어_있어도_종가가_있으면_종가로_채워_살린다() {
        long first = Instant.parse("2026-11-11T14:30:00Z").getEpochSecond();
        long second = Instant.parse("2026-11-12T14:30:00Z").getEpochSecond();
        YahooDailyResponse response =
                new YahooDailyResponse(new YahooDailyResponse.Chart(List.of(new YahooDailyResponse.Result(
                        List.of(first, second),
                        new YahooDailyResponse.Indicators(List.of(new YahooDailyResponse.Quote(
                                java.util.Arrays.asList(100.0, null),
                                java.util.Arrays.asList(101.0, 111.0),
                                java.util.Arrays.asList(99.0, 109.0),
                                java.util.Arrays.asList(100.5, 110.0),
                                java.util.Arrays.asList(10L, 20L)))),
                        null))));

        List<YahooFinanceQuoteClient.DailyBar> bars = YahooFinanceQuoteClient.toDailyBars("AAPL", response);

        assertThat(bars).hasSize(2);
        YahooFinanceQuoteClient.DailyBar filled = bars.get(1);
        assertThat(filled.date()).isEqualTo(LocalDate.of(2026, 11, 12));
        assertThat(filled.close()).isEqualByComparingTo("110.0");
        assertThat(filled.open()).isEqualByComparingTo("110.0");
        assertThat(filled.high()).isEqualByComparingTo("111.0");
        assertThat(filled.low()).isEqualByComparingTo("109.0");
    }

    @Test
    void 종가가_없는_봉은_건너뛴다() {
        long first = Instant.parse("2026-11-11T14:30:00Z").getEpochSecond();
        long second = Instant.parse("2026-11-12T14:30:00Z").getEpochSecond();
        YahooDailyResponse response =
                new YahooDailyResponse(new YahooDailyResponse.Chart(List.of(new YahooDailyResponse.Result(
                        List.of(first, second),
                        new YahooDailyResponse.Indicators(List.of(new YahooDailyResponse.Quote(
                                java.util.Arrays.asList(100.0, 110.0),
                                java.util.Arrays.asList(101.0, 111.0),
                                java.util.Arrays.asList(99.0, 109.0),
                                java.util.Arrays.asList(100.5, null),
                                java.util.Arrays.asList(10L, 20L)))),
                        null))));

        List<YahooFinanceQuoteClient.DailyBar> bars = YahooFinanceQuoteClient.toDailyBars("^N225", response);

        assertThat(bars).hasSize(1);
        assertThat(bars.getFirst().date()).isEqualTo(LocalDate.of(2026, 11, 11));
    }

    @Test
    void 조기_마감일처럼_일봉이_마감_시각으로_찍혀도_거래소_달력_날짜로_읽는다() {
        // 2026-11-27(13:00 마감): 야후가 일봉을 장 시작(14:30Z)이 아니라 마감 무렵(18:38Z)으로 찍었다. 한국 달력으로는 11/28 03:38이다.
        long earlyClose = Instant.parse("2026-11-27T18:38:39Z").getEpochSecond();
        YahooDailyResponse response = dailyResponse(earlyClose, "America/New_York");

        List<YahooFinanceQuoteClient.DailyBar> bars = YahooFinanceQuoteClient.toDailyBars("^GSPC", response);

        assertThat(bars).hasSize(1);
        assertThat(bars.getFirst().date()).isEqualTo(LocalDate.of(2026, 11, 27));
    }

    @Test
    void 거래소_시간대가_없거나_잘못되면_한국_달력으로_읽는다() {
        long open = Instant.parse("2026-11-12T14:30:00Z").getEpochSecond();

        assertThat(YahooFinanceQuoteClient.toDailyBars("^N225", dailyResponse(open, null))
                        .getFirst()
                        .date())
                .isEqualTo(LocalDate.of(2026, 11, 12));
        assertThat(YahooFinanceQuoteClient.toDailyBars("^N225", dailyResponse(open, "Not/AZone"))
                        .getFirst()
                        .date())
                .isEqualTo(LocalDate.of(2026, 11, 12));
    }

    @Test
    void 도쿄_일봉은_거래소와_한국_달력이_같아_날짜가_그대로다() {
        long tokyoOpen = Instant.parse("2026-11-12T00:00:00Z").getEpochSecond();

        assertThat(YahooFinanceQuoteClient.toDailyBars("7203.T", dailyResponse(tokyoOpen, "Asia/Tokyo"))
                        .getFirst()
                        .date())
                .isEqualTo(LocalDate.of(2026, 11, 12));
    }

    private static YahooDailyResponse dailyResponse(long timestamp, String exchangeTimezone) {
        return new YahooDailyResponse(new YahooDailyResponse.Chart(List.of(new YahooDailyResponse.Result(
                List.of(timestamp),
                new YahooDailyResponse.Indicators(List.of(new YahooDailyResponse.Quote(
                        List.of(100.0), List.of(101.0), List.of(99.0), List.of(100.5), List.of(10L)))),
                exchangeTimezone == null ? null : new YahooDailyResponse.Meta(exchangeTimezone)))));
    }

    private static YahooSessionResponse sessionResponse(List<Long> timestamps, long regularEnd) {
        return new YahooSessionResponse(new YahooSessionResponse.Chart(List.of(new YahooSessionResponse.Result(
                new YahooSessionResponse.Meta(
                        new YahooSessionResponse.CurrentTradingPeriod(new YahooSessionResponse.Period(regularEnd))),
                timestamps))));
    }

    @Test
    void 여러_종목_응답에서_전일_종가와_세션_시각과_빈칸을_뺀_5분_가격을_읽는다() {
        YahooSparkResponse.TradingPeriods periods = new YahooSparkResponse.TradingPeriods(
                new YahooSparkResponse.Period(1000L, 2000L),
                new YahooSparkResponse.Period(2000L, 3000L),
                new YahooSparkResponse.Period(3000L, 4000L));
        YahooSparkResponse response = new YahooSparkResponse(new YahooSparkResponse.Spark(List.of(
                new YahooSparkResponse.Result(
                        "AAPL",
                        List.of(new YahooSparkResponse.Response(
                                new YahooSparkResponse.Meta(null, 100.0, periods, 103.0, 99.5, 4567L, null),
                                List.of(1000L, 1300L, 1600L),
                                new YahooSparkResponse.Indicators(List.of(
                                        new YahooSparkResponse.Closes(java.util.Arrays.asList(101.0, null, 102.5))))))),
                // 전일 종가가 없는 종목은 뺀다.
                new YahooSparkResponse.Result(
                        "MSFT",
                        List.of(new YahooSparkResponse.Response(
                                new YahooSparkResponse.Meta(null, null, periods, null, null, null, null),
                                List.of(),
                                null))))));

        List<YahooFinanceQuoteClient.ExtendedQuote> quotes = YahooFinanceQuoteClient.toExtendedQuotes(response);

        assertThat(quotes).hasSize(1);
        YahooFinanceQuoteClient.ExtendedQuote aapl = quotes.getFirst();
        assertThat(aapl.symbol()).isEqualTo("AAPL");
        assertThat(aapl.previousClose()).isEqualByComparingTo("100");
        assertThat(aapl.sessions().preStart()).isEqualTo(Instant.ofEpochSecond(1000));
        assertThat(aapl.sessions().regularStart()).isEqualTo(Instant.ofEpochSecond(2000));
        assertThat(aapl.prices())
                .extracting(YahooFinanceQuoteClient.PricePoint::time)
                .containsExactly(Instant.ofEpochSecond(1000), Instant.ofEpochSecond(1600));
        assertThat(aapl.prices().getLast().price()).isEqualByComparingTo("102.5");
        // 묶음 응답은 오늘 고가·저가·거래량만 있고 시가는 없다.
        assertThat(aapl.today().open()).isNull();
        assertThat(aapl.today().high()).isEqualByComparingTo("103");
        assertThat(aapl.today().low()).isEqualByComparingTo("99.5");
        assertThat(aapl.today().volume()).isEqualTo(4567L);
    }

    @Test
    void 도쿄_묶음_응답은_마지막_5분_가격을_현재가로_칸_끝을_체결_시각으로_쓴다() {
        Instant slotStart = Instant.parse("2026-11-27T06:25:00Z"); // 15:25 KST 칸, 장 마감 칸
        YahooFinanceQuoteClient.ExtendedQuote extended = extended(
                new YahooFinanceQuoteClient.PricePoint(slotStart.minusSeconds(300), new java.math.BigDecimal("3390")),
                new YahooFinanceQuoteClient.PricePoint(slotStart, new java.math.BigDecimal("3397")));

        YahooFinanceQuoteClient.Quote closed =
                YahooFinanceQuoteClient.toTokyoQuote(extended, Instant.parse("2026-11-27T06:58:00Z"));
        YahooFinanceQuoteClient.Quote running =
                YahooFinanceQuoteClient.toTokyoQuote(extended, Instant.parse("2026-11-27T06:27:10Z"));

        assertThat(closed.currentPrice()).isEqualByComparingTo("3397");
        assertThat(closed.previousClose()).isEqualByComparingTo("3312");
        // 마감 칸은 끝(15:30)이 체결 시각이라 15:30 종가 시세로 저장된다.
        assertThat(closed.marketTime()).isEqualTo(Instant.parse("2026-11-27T06:30:00Z"));
        // 아직 진행 중인 칸은 지금 시각이다.
        assertThat(running.marketTime()).isEqualTo(Instant.parse("2026-11-27T06:27:10Z"));
        assertThat(closed.today()).isNull();
    }

    @Test
    void 도쿄_묶음_응답에_가격이_없으면_그_종목은_없는_것으로_본다() {
        assertThat(YahooFinanceQuoteClient.toTokyoQuote(extended(), Instant.parse("2026-11-27T06:58:00Z")))
                .isNull();
    }

    private static YahooFinanceQuoteClient.ExtendedQuote extended(YahooFinanceQuoteClient.PricePoint... points) {
        return new YahooFinanceQuoteClient.ExtendedQuote(
                "7203.T",
                new java.math.BigDecimal("3312"),
                new YahooFinanceQuoteClient.SessionTimes(
                        Instant.parse("2026-11-27T00:00:00Z"),
                        Instant.parse("2026-11-27T00:00:00Z"),
                        Instant.parse("2026-11-27T06:30:00Z"),
                        Instant.parse("2026-11-27T06:30:00Z")),
                List.of(points));
    }

    @Test
    void 우리_표기를_예전과_같은_야후_심볼로_바꾼다() {
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.stock(Country.JP, "7203")))
                .isEqualTo("7203.T");
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.index(Country.JP)))
                .isEqualTo("^N225");
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.stock(Country.US, "BRK-B")))
                .isEqualTo("BRK-B");
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.index(Country.US)))
                .isEqualTo("^GSPC");
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.index(Country.TW)))
                .isEqualTo("^TWII");
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.stock(Country.TW, "2330")))
                .isEqualTo("2330.TW");
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.otcStock(Country.TW, "6488")))
                .isEqualTo("6488.TWO");
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.exchangeRate(Country.US)))
                .isEqualTo("KRW=X");
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.exchangeRate(Country.JP)))
                .isEqualTo("JPYKRW=X");
        assertThat(YahooFinanceQuoteClient.symbolOf(Instrument.exchangeRate(Country.TW)))
                .isEqualTo("TWDKRW=X");
    }

    @Test
    void 묶음_결과의_야후_심볼을_우리_코드로_되돌리고_요청하지_않은_심볼은_버린다() {
        List<YahooFinanceQuoteClient.ExtendedQuote> quotes = List.of(
                new YahooFinanceQuoteClient.ExtendedQuote("2914.T", BigDecimal.ONE, null, List.of()),
                new YahooFinanceQuoteClient.ExtendedQuote("^GSPC", BigDecimal.ONE, null, List.of()),
                new YahooFinanceQuoteClient.ExtendedQuote("9999.T", BigDecimal.ONE, null, List.of()));

        List<YahooFinanceQuoteClient.ExtendedQuote> converted =
                YahooFinanceQuoteClient.toOurCodes(quotes, Map.of("2914.T", "2914", "^GSPC", "SPX"));

        assertThat(converted)
                .extracting(YahooFinanceQuoteClient.ExtendedQuote::symbol)
                .containsExactly("2914", "SPX");
    }

    @Test
    void HTTP_오류는_출처와_상관없는_예외로_바꾸고_429면_호출_제한으로_표시한다() {
        assertThatThrownBy(() -> YahooFinanceQuoteClient.call(() -> {
                    throw HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "", null, null, null);
                }))
                .isInstanceOfSatisfying(QuoteFetchException.class, failure -> {
                    assertThat(failure.rateLimited()).isTrue();
                    assertThat(failure.status()).startsWith("429");
                    assertThat(QuoteFetchException.reasonOf(failure)).isEqualTo("TooManyRequests");
                });
        assertThatThrownBy(() -> YahooFinanceQuoteClient.call(() -> {
                    throw HttpServerErrorException.create(HttpStatus.BAD_GATEWAY, "", null, null, null);
                }))
                .isInstanceOfSatisfying(QuoteFetchException.class, failure -> assertThat(failure.rateLimited())
                        .isFalse());
    }

    @Test
    void 응답_내용이_비정상인_예외는_바꾸지_않는다() {
        assertThatThrownBy(() -> YahooFinanceQuoteClient.call(() -> {
                    throw new IllegalStateException("야후 응답에 시세가 없습니다");
                }))
                .isExactlyInstanceOf(IllegalStateException.class);
    }

    @Test
    void 최근_가격은_5분_값과_거래소_날짜별_종가를_우리_코드로_합친다() {
        // 2026-12-24 09:30 뉴욕과, 한국 날짜로는 다음 날인 2026-12-24 18:00 뉴욕(진행 중인 일봉)
        YahooSparkResponse intraday = recentSpark("ES=F", List.of(1798122600L, 1798122900L), 7494.0, null);
        YahooSparkResponse daily = recentSpark("ES=F", List.of(1798036200L, 1798153200L), 7441.5, 7494.25);

        var recent = YahooFinanceQuoteClient.toRecentPrices(intraday, daily, Map.of("ES=F", "SP500_FUTURES"));

        assertThat(recent).hasSize(1);
        assertThat(recent.getFirst().symbol()).isEqualTo("SP500_FUTURES");
        assertThat(recent.getFirst().prices())
                .containsExactly(new QuoteSource.PricePoint(
                        Instant.ofEpochSecond(1798122600L), java.math.BigDecimal.valueOf(7494.0)));
        assertThat(recent.getFirst().dailyCloses())
                .containsExactly(
                        Map.entry(LocalDate.of(2026, 12, 23), java.math.BigDecimal.valueOf(7441.5)),
                        Map.entry(LocalDate.of(2026, 12, 24), java.math.BigDecimal.valueOf(7494.25)));
    }

    @Test
    void 일봉이_없는_대상은_최근_가격에서_빠진다() {
        YahooSparkResponse intraday = recentSpark("ES=F", List.of(1798122600L, 1798122900L), 7494.0, 7495.0);
        YahooSparkResponse daily = recentSpark("CL=F", List.of(1798036200L, 1798122600L), 81.0, 82.0);

        assertThat(YahooFinanceQuoteClient.toRecentPrices(
                        intraday, daily, Map.of("ES=F", "SP500_FUTURES", "CL=F", "WTI_FUTURES")))
                .isEmpty();
    }

    @Test
    void 간밤_지표는_모두_야후_심볼이_있다() {
        for (var indicator : kr.co.marketry.domain.stock.enums.OvernightIndicator.values()) {
            assertThat(YahooFinanceQuoteClient.symbolOf(indicator.getInstrument()))
                    .isNotBlank();
        }
    }

    @Test
    void 간밤_지표는_야후에_한_번에_물어볼_수_있는_수를_넘지_않는다() {
        assertThat(kr.co.marketry.domain.stock.enums.OvernightIndicator.values())
                .hasSizeLessThanOrEqualTo(YahooFinanceQuoteClient.SPARK_MAX_SYMBOLS);
    }

    @Test
    void 비어_온_5분_가격만_한_달치로_다시_받는다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(containsString("range=1mo&interval=1d")))
                .andRespond(withSuccess(spark(sparkOf("ES=F", 7441.5), sparkOf("NVDA", 180.0)), JSON));
        server.expect(requestTo(containsString("range=5d")))
                .andRespond(withSuccess(spark(sparkOf("ES=F", null), sparkOf("NVDA", 181.0)), JSON));
        server.expect(requestTo(allOf(containsString("range=1mo&interval=5m"), not(containsString("NVDA")))))
                .andRespond(withSuccess(spark(sparkOf("ES=F", 7494.0)), JSON));

        var recent = new YahooFinanceQuoteClient(builder.build()).fetchRecentPrices(FUTURES_AND_NVIDIA);

        assertThat(recent)
                .extracting(prices -> prices.prices().getFirst().price().doubleValue())
                .containsExactly(7494.0, 181.0);
        server.verify();
    }

    @Test
    void 한_달치를_받지_못해도_먼저_받은_가격은_쓴다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(containsString("range=1mo&interval=1d")))
                .andRespond(withSuccess(spark(sparkOf("ES=F", 7441.5), sparkOf("NVDA", 180.0)), JSON));
        server.expect(requestTo(containsString("range=5d")))
                .andRespond(withSuccess(spark(sparkOf("ES=F", null), sparkOf("NVDA", 181.0)), JSON));
        server.expect(requestTo(containsString("range=1mo&interval=5m"))).andRespond(withServerError());

        var recent = new YahooFinanceQuoteClient(builder.build()).fetchRecentPrices(FUTURES_AND_NVIDIA);

        assertThat(recent).extracting(prices -> prices.prices().size()).containsExactly(0, 1);
    }

    private static final MediaType JSON = MediaType.APPLICATION_JSON;
    private static final List<Instrument> FUTURES_AND_NVIDIA =
            List.of(Instrument.indicator(Country.US, "SP500_FUTURES"), Instrument.stock(Country.US, "NVDA"));

    private static String spark(String... results) {
        return "{\"spark\":{\"result\":[" + String.join(",", results) + "]}}";
    }

    /** 가격이 null이면 야후가 선물을 비워 주던 모양처럼 시각과 가격이 없다. */
    private static String sparkOf(String symbol, Double price) {
        String times = price == null ? "" : "\"timestamp\":[1798122600],";
        String quote = price == null ? "{}" : "{\"close\":[" + price + "]}";
        return "{\"symbol\":\"" + symbol + "\",\"response\":[{\"meta\":{\"exchangeTimezoneName\":\"America/New_York\"},"
                + times + "\"indicators\":{\"quote\":[" + quote + "]}}]}";
    }

    private static YahooSparkResponse recentSpark(String symbol, List<Long> times, Double first, Double second) {
        var closes = new YahooSparkResponse.Closes(java.util.Arrays.asList(first, second));
        return new YahooSparkResponse(new YahooSparkResponse.Spark(List.of(new YahooSparkResponse.Result(
                symbol,
                List.of(new YahooSparkResponse.Response(
                        new YahooSparkResponse.Meta(null, null, null, null, null, null, "America/New_York"),
                        times,
                        new YahooSparkResponse.Indicators(List.of(closes))))))));
    }
}
