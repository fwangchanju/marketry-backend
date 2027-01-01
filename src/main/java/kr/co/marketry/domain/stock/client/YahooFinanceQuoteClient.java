package kr.co.marketry.domain.stock.client;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.stock.dto.YahooChartResponse;
import kr.co.marketry.domain.stock.dto.YahooDailyResponse;
import kr.co.marketry.domain.stock.dto.YahooSessionResponse;
import kr.co.marketry.domain.stock.dto.YahooSparkResponse;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * 야후 파이낸스에서 일본·미국·대만(장중) 시세와 환율을 받는 연결 코드. 우리 표기({@link Instrument})와 야후 표기(도쿄 종목 접미사 .T, 지수 ^N225·^GSPC,
 * 환율 KRW=X·JPYKRW=X·TWDKRW=X)를 서로 바꾸는 일은 이 클래스 안에서만 한다.
 *
 * <p>공식 데이터 제공 API가 아니라서 주소나 응답 모양이 바뀌거나 막힐 수 있다. 응답이 비정상이면 예외를 던져 호출부가
 * 기존 시세를 유지하게 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class YahooFinanceQuoteClient implements QuoteSource {

    public static final String SOURCE_NAME = "yahoo";

    private static final String CHART_URL =
            "https://query1.finance.yahoo.com/v8/finance/chart/{symbol}?interval=1d&range=1d";
    private static final String DAILY_URL =
            "https://query1.finance.yahoo.com/v8/finance/chart/{symbol}?interval=1d&period1={from}&period2={to}&events=split";
    private static final String SESSION_URL =
            "https://query1.finance.yahoo.com/v8/finance/chart/{symbol}?interval=1d&range=5d";
    private static final String MARKET_VALUE_URL =
            "https://query1.finance.yahoo.com/ws/fundamentals-timeseries/v1/finance/timeseries/{symbol}"
                    + "?type=trailingMarketCap,quarterlyOrdinarySharesNumber&period1={from}&period2={to}";
    private static final String MARKET_VALUE_TYPE = "trailingMarketCap";
    private static final String SHARES_TYPE = "quarterlyOrdinarySharesNumber";
    // 주식 수 기록 날짜(분기 말)가 휴장일이어도 그 앞 거래일 종가를 찾을 수 있게 앞으로 넉넉히 받는다.
    private static final int SHARES_CLOSE_LOOKBACK_DAYS = 10;
    // 여러 종목의 오늘 5분 가격(장 밖 포함)과 전일 종가, 그날 프리·정규·애프터 시각. 한 번에 20종목까지 받는다.
    private static final String SPARK_URL = "https://query1.finance.yahoo.com/v7/finance/spark"
            + "?symbols={symbols}&range=1d&interval=5m&includePrePost=true";
    private static final String RECENT_PRICES_URL = "https://query1.finance.yahoo.com/v7/finance/spark"
            + "?symbols={symbols}&range=5d&interval=5m&includePrePost=true";
    // 5일치에서 선물의 5분 가격만 통째로 비어 오는 때가 있다. 그때도 한 달치에는 들어 있다(2026-12-31 14시 이후 확인).
    private static final String MONTH_PRICES_URL = "https://query1.finance.yahoo.com/v7/finance/spark"
            + "?symbols={symbols}&range=1mo&interval=5m&includePrePost=true";
    private static final String RECENT_DAILY_URL =
            "https://query1.finance.yahoo.com/v7/finance/spark?symbols={symbols}&range=1mo&interval=1d";
    public static final int SPARK_MAX_SYMBOLS = 20;
    private static final long SPARK_SLOT_MINUTES = 5;
    private static final String TOKYO_SUFFIX = ".T";
    private static final String TAIPEI_SUFFIX = ".TW";
    private static final String TAIPEI_OTC_SUFFIX = ".TWO";
    private static final String USER_AGENT = "Mozilla/5.0";

    private final RestClient restClient;

    @Override
    public String sourceName() {
        return SOURCE_NAME;
    }

    @Override
    public int maxBatchSize() {
        return SPARK_MAX_SYMBOLS;
    }

    /** 우리 표기를 야후 심볼로 바꾼다. */
    static String symbolOf(Instrument instrument) {
        return switch (instrument.kind()) {
            case STOCK ->
                switch (instrument.country()) {
                    case JP -> instrument.code() + TOKYO_SUFFIX;
                    case US -> instrument.code();
                    case TW -> instrument.code() + TAIPEI_SUFFIX;
                    default -> throw unsupported(instrument);
                };
            case OTC_STOCK ->
                switch (instrument.country()) {
                    case TW -> instrument.code() + TAIPEI_OTC_SUFFIX;
                    default -> throw unsupported(instrument);
                };
            case INDEX ->
                switch (instrument.country()) {
                    case JP -> "^N225";
                    case US -> "^GSPC";
                    case TW -> "^TWII";
                    default -> throw unsupported(instrument);
                };
            case EXCHANGE_RATE ->
                switch (instrument.country()) {
                    case US -> "KRW=X";
                    case JP -> "JPYKRW=X";
                    case TW -> "TWDKRW=X";
                    default -> throw unsupported(instrument);
                };
            case INDICATOR ->
                switch (instrument.code()) {
                    case "SP500_FUTURES" -> "ES=F";
                    case "NASDAQ100_FUTURES" -> "NQ=F";
                    case "RUSSELL2000_FUTURES" -> "RTY=F";
                    case "WTI_FUTURES" -> "CL=F";
                    case "GOLD_FUTURES" -> "GC=F";
                    case "SILVER_FUTURES" -> "SI=F";
                    case "COPPER_FUTURES" -> "HG=F";
                    case "US_TREASURY_10Y" -> "^TNX";
                    case "VIX" -> "^VIX";
                    case "USD_EUR" -> "EUR=X";
                    case "USD_JPY" -> "JPY=X";
                    case "DOW_FUTURES" -> "YM=F";
                    case "DOLLAR_INDEX" -> "DX-Y.NYB";
                    default -> throw unsupported(instrument);
                };
        };
    }

    private static IllegalArgumentException unsupported(Instrument instrument) {
        return new IllegalArgumentException("야후에서 받지 않는 대상입니다: " + instrument);
    }

    // 오류 문구에 쓰는 이름. 도쿄 종목은 예전처럼 접미사 없는 종목 코드, 나머지는 야후 심볼이다.
    private static String labelOf(Instrument instrument) {
        return instrument.kind() == Instrument.Kind.STOCK && instrument.country() == Country.JP
                ? instrument.code()
                : symbolOf(instrument);
    }

    /** HTTP 오류를 출처와 상관없는 예외로 바꾼다. 응답 내용이 비정상인 경우의 예외는 그대로 둔다. */
    static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException failure) {
            throw new QuoteFetchException(
                    failure.getStatusCode().toString(),
                    failure.getStatusCode().isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS),
                    failure);
        }
    }

    /** 하나의 시세와 오늘 일봉(시가 포함). 일본은 묶음 응답에 없는 시가를 종목마다 하루 한 번 받을 때 쓴다. */
    @Override
    public Quote fetchQuote(Instrument instrument) {
        YahooChartResponse response = call(() -> restClient
                .get()
                .uri(CHART_URL, symbolOf(instrument))
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .retrieve()
                .body(YahooChartResponse.class));
        return toQuote(labelOf(instrument), response);
    }

    /**
     * 여러 종목(최대 {@link #SPARK_MAX_SYMBOLS}개)의 지금 시세를 한 번에 받는다(2026-11-27, 일본). 응답에 없거나 값이 비정상인 종목은 결과에서 빠진다.
     * 오늘 일봉은 고가·저가·거래량만 있고 시가는 이 요청에 없어 비어 있다. 시가는 수집기가 종목마다 하루 한 번 {@link #fetchQuote}로 받는다.
     */
    @Override
    public Map<String, Quote> fetchLatestQuotes(List<Instrument> instruments) {
        Instant now = Instant.now();
        Map<String, Quote> quotes = new HashMap<>();
        for (ExtendedQuote extended : fetchIntradayQuotes(instruments)) {
            Quote quote = toTokyoQuote(extended, now);
            if (quote != null) {
                quotes.put(extended.symbol(), quote);
            }
        }
        return quotes;
    }

    /**
     * 5분 가격의 마지막 값을 현재가로, 그 5분 칸의 끝(아직 진행 중이면 지금)을 체결 시각으로 쓴다. 마감 동시호가
     * 가격은 15:30 칸에 있어 체결 시각이 15:35가 된다. 이를 15:30 종가로 저장하는 것은 수집기가 한다. 가격이 하나도 없으면 null이다. 개장 전에는 어제 칸이 와서 체결 시각이 어제 날짜가 되므로 오늘 시세로 세지 않는다.
     */
    static Quote toTokyoQuote(ExtendedQuote extended, Instant now) {
        if (extended.prices().isEmpty()) {
            return null;
        }
        PricePoint last = extended.prices().getLast();
        Instant slotEnd = last.time().plus(Duration.ofMinutes(SPARK_SLOT_MINUTES));
        return new Quote(
                last.price(), extended.previousClose(), slotEnd.isAfter(now) ? now : slotEnd, extended.today());
    }

    /** 지수의 가장 최근 일봉 날짜와 그날 정규장 종료 시각. 장중이면 오늘 봉이 최신으로 온다. */
    @Override
    public IndexSession fetchIndexSession(Instrument instrument) {
        String symbol = symbolOf(instrument);
        YahooSessionResponse response = call(() -> restClient
                .get()
                .uri(SESSION_URL, symbol)
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .retrieve()
                .body(YahooSessionResponse.class));
        return toIndexSession(symbol, response);
    }

    static IndexSession toIndexSession(String symbol, YahooSessionResponse response) {
        if (response == null
                || response.chart() == null
                || response.chart().result() == null
                || response.chart().result().isEmpty()) {
            throw new IllegalStateException("야후 응답에 장 시간이 없습니다: " + symbol);
        }
        YahooSessionResponse.Result result = response.chart().result().getFirst();
        if (result.timestamp() == null
                || result.timestamp().isEmpty()
                || result.meta() == null
                || result.meta().currentTradingPeriod() == null
                || result.meta().currentTradingPeriod().regular() == null
                || result.meta().currentTradingPeriod().regular().end() == null) {
            throw new IllegalStateException("야후 응답에 장 시간이 없습니다: " + symbol);
        }
        return new IndexSession(
                Instant.ofEpochSecond(result.timestamp().getLast())
                        .atZone(Zone.KST.zoneId())
                        .toLocalDate(),
                Instant.ofEpochSecond(
                        result.meta().currentTradingPeriod().regular().end()));
    }

    static Quote toQuote(String stockCode, YahooChartResponse response) {
        if (response == null
                || response.chart() == null
                || response.chart().result() == null
                || response.chart().result().isEmpty()
                || response.chart().result().getFirst().meta() == null) {
            throw new IllegalStateException("야후 응답에 시세가 없습니다: " + stockCode);
        }
        YahooChartResponse.Meta meta = response.chart().result().getFirst().meta();
        if (meta.regularMarketPrice() == null
                || meta.chartPreviousClose() == null
                || meta.regularMarketTime() == null
                || meta.regularMarketPrice() <= 0
                || meta.chartPreviousClose() <= 0) {
            throw new IllegalStateException("야후 시세 값이 비정상입니다: " + stockCode);
        }
        return new Quote(
                BigDecimal.valueOf(meta.regularMarketPrice()),
                BigDecimal.valueOf(meta.chartPreviousClose()),
                Instant.ofEpochSecond(meta.regularMarketTime()),
                todayBarOf(response.chart().result().getFirst().indicators()));
    }

    // 응답의 마지막 일봉. 값이 하나라도 비면 쓰지 않는다(일봉 없이도 시세는 저장한다).
    private static TodayBar todayBarOf(YahooChartResponse.Indicators indicators) {
        if (indicators == null
                || indicators.quote() == null
                || indicators.quote().isEmpty()) {
            return null;
        }
        YahooChartResponse.Bar bar = indicators.quote().getFirst();
        Double open = last(bar.open());
        Double high = last(bar.high());
        Double low = last(bar.low());
        Long volume = bar.volume() == null || bar.volume().isEmpty()
                ? null
                : bar.volume().getLast();
        if (open == null || high == null || low == null || volume == null || open <= 0 || high <= 0 || low <= 0) {
            return null;
        }
        return new TodayBar(BigDecimal.valueOf(open), BigDecimal.valueOf(high), BigDecimal.valueOf(low), volume);
    }

    private static Double last(List<Double> values) {
        return values == null || values.isEmpty() ? null : values.getLast();
    }

    /**
     * 여러 종목(최대 {@link #SPARK_MAX_SYMBOLS}개)의 오늘 5분 가격과 전일 종가, 그날 세션 시각을 한 번에 받는다. 장 밖(프리·애프터) 가격도 온다.
     * 응답에 없거나 값이 비정상인 종목은 결과에서 빠진다.
     */
    @Override
    public List<ExtendedQuote> fetchIntradayQuotes(List<Instrument> instruments) {
        Map<String, String> codeBySymbol = new LinkedHashMap<>();
        for (Instrument instrument : instruments) {
            codeBySymbol.put(symbolOf(instrument), instrument.code());
        }
        YahooSparkResponse response = call(() -> restClient
                .get()
                .uri(SPARK_URL, String.join(",", codeBySymbol.keySet()))
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .retrieve()
                .body(YahooSparkResponse.class));
        return toOurCodes(toExtendedQuotes(response), codeBySymbol);
    }

    @Override
    public List<RecentPrices> fetchRecentPrices(List<Instrument> instruments) {
        Map<String, String> codeBySymbol = new LinkedHashMap<>();
        for (Instrument instrument : instruments) {
            codeBySymbol.put(symbolOf(instrument), instrument.code());
        }
        String symbols = String.join(",", codeBySymbol.keySet());
        YahooSparkResponse daily = fetchSpark(RECENT_DAILY_URL, symbols);
        List<RecentPrices> recent = toRecentPrices(fetchSpark(RECENT_PRICES_URL, symbols), daily, codeBySymbol);
        return fillEmptyPrices(recent, daily, codeBySymbol);
    }

    /** 5분 가격이 비어 온 대상만 한 달치로 다시 받는다. 다시 받지 못해도 먼저 받은 대상은 그대로 쓴다. */
    private List<RecentPrices> fillEmptyPrices(
            List<RecentPrices> recent, YahooSparkResponse daily, Map<String, String> codeBySymbol) {
        List<String> emptyCodes = recent.stream()
                .filter(prices -> prices.prices().isEmpty())
                .map(RecentPrices::symbol)
                .toList();
        if (emptyCodes.isEmpty()) {
            return recent;
        }
        String symbols = codeBySymbol.entrySet().stream()
                .filter(entry -> emptyCodes.contains(entry.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.joining(","));
        try {
            Map<String, RecentPrices> filled =
                    toRecentPrices(fetchSpark(MONTH_PRICES_URL, symbols), daily, codeBySymbol).stream()
                            .collect(Collectors.toMap(RecentPrices::symbol, Function.identity()));
            return recent.stream()
                    .map(prices -> filled.getOrDefault(prices.symbol(), prices))
                    .toList();
        } catch (RuntimeException failure) {
            log.warn("[야후] 비어 온 5분 가격을 다시 받지 못함: {} | context : {}", QuoteFetchException.reasonOf(failure), symbols);
            return recent;
        }
    }

    private YahooSparkResponse fetchSpark(String url, String symbols) {
        return call(() -> restClient
                .get()
                .uri(url, symbols)
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .retrieve()
                .body(YahooSparkResponse.class));
    }

    /** 5분 가격과 일봉 두 응답을 대상별로 합친다. 어느 한쪽이라도 없는 대상은 뺀다. */
    static List<RecentPrices> toRecentPrices(
            YahooSparkResponse intraday, YahooSparkResponse daily, Map<String, String> codeBySymbol) {
        Map<String, YahooSparkResponse.Response> dailyBySymbol = responseBySymbol(daily);
        List<RecentPrices> recent = new ArrayList<>();
        for (Map.Entry<String, YahooSparkResponse.Response> entry :
                responseBySymbol(intraday).entrySet()) {
            String code = codeBySymbol.get(entry.getKey());
            YahooSparkResponse.Response dailyBody = dailyBySymbol.get(entry.getKey());
            if (code == null || dailyBody == null) {
                continue;
            }
            ZoneId zone =
                    zoneOf(dailyBody.meta() == null ? null : dailyBody.meta().exchangeTimezoneName());
            NavigableMap<LocalDate, BigDecimal> closes = new TreeMap<>();
            for (PricePoint point : pricesOf(dailyBody)) {
                closes.put(point.time().atZone(zone).toLocalDate(), point.price());
            }
            recent.add(new RecentPrices(code, pricesOf(entry.getValue()), closes));
        }
        return recent;
    }

    private static Map<String, YahooSparkResponse.Response> responseBySymbol(YahooSparkResponse response) {
        if (response == null || response.spark() == null || response.spark().result() == null) {
            throw new IllegalStateException("야후 여러 종목 응답에 시세가 없습니다");
        }
        Map<String, YahooSparkResponse.Response> bySymbol = new LinkedHashMap<>();
        for (YahooSparkResponse.Result result : response.spark().result()) {
            if (result != null
                    && result.symbol() != null
                    && result.response() != null
                    && result.response().isEmpty() == false) {
                bySymbol.put(result.symbol(), result.response().getFirst());
            }
        }
        return bySymbol;
    }

    /** 야후 심볼을 요청한 우리 코드로 되돌린다. 요청하지 않은 심볼은 버린다. */
    static List<ExtendedQuote> toOurCodes(List<ExtendedQuote> quotes, Map<String, String> codeBySymbol) {
        List<ExtendedQuote> converted = new ArrayList<>(quotes.size());
        for (ExtendedQuote quote : quotes) {
            String code = codeBySymbol.get(quote.symbol());
            if (code != null) {
                converted.add(quote.withSymbol(code));
            }
        }
        return converted;
    }

    static List<ExtendedQuote> toExtendedQuotes(YahooSparkResponse response) {
        if (response == null || response.spark() == null || response.spark().result() == null) {
            throw new IllegalStateException("야후 여러 종목 응답에 시세가 없습니다");
        }
        List<ExtendedQuote> quotes = new ArrayList<>();
        for (YahooSparkResponse.Result result : response.spark().result()) {
            ExtendedQuote quote = toExtendedQuote(result);
            if (quote != null) {
                quotes.add(quote);
            }
        }
        return quotes;
    }

    // 전일 종가나 세션 시각이 없으면 그 종목은 쓰지 않는다. 가격이 빈 5분 칸(거래 없음)은 뺀다.
    private static ExtendedQuote toExtendedQuote(YahooSparkResponse.Result result) {
        if (result == null
                || result.symbol() == null
                || result.response() == null
                || result.response().isEmpty()) {
            return null;
        }
        YahooSparkResponse.Response body = result.response().getFirst();
        YahooSparkResponse.Meta meta = body.meta();
        if (meta == null || meta.currentTradingPeriod() == null) {
            return null;
        }
        Double previousClose = meta.previousClose() == null ? meta.chartPreviousClose() : meta.previousClose();
        SessionTimes sessions = toSessionTimes(meta.currentTradingPeriod());
        if (previousClose == null || previousClose <= 0 || sessions == null) {
            return null;
        }
        return new ExtendedQuote(
                result.symbol(), BigDecimal.valueOf(previousClose), sessions, pricesOf(body), dayRangeOf(meta));
    }

    // 가격이 빈 칸(거래 없음)은 뺀다.
    private static List<PricePoint> pricesOf(YahooSparkResponse.Response body) {
        List<PricePoint> prices = new ArrayList<>();
        List<Double> closes = body.indicators() == null
                        || body.indicators().quote() == null
                        || body.indicators().quote().isEmpty()
                ? null
                : body.indicators().quote().getFirst().close();
        if (body.timestamp() != null && closes != null) {
            for (int index = 0; index < body.timestamp().size() && index < closes.size(); index++) {
                Double close = closes.get(index);
                if (close != null && close > 0) {
                    prices.add(new PricePoint(
                            Instant.ofEpochSecond(body.timestamp().get(index)), BigDecimal.valueOf(close)));
                }
            }
        }
        return prices;
    }

    // 묶음 응답의 오늘 고가·저가·거래량. 시가는 없어 비운다. 값이 하나라도 비면 쓰지 않는다.
    private static TodayBar dayRangeOf(YahooSparkResponse.Meta meta) {
        Double high = meta.regularMarketDayHigh();
        Double low = meta.regularMarketDayLow();
        Long volume = meta.regularMarketVolume();
        if (high == null || low == null || volume == null || high <= 0 || low <= 0) {
            return null;
        }
        return new TodayBar(null, BigDecimal.valueOf(high), BigDecimal.valueOf(low), volume);
    }

    private static SessionTimes toSessionTimes(YahooSparkResponse.TradingPeriods periods) {
        if (periods.pre() == null
                || periods.regular() == null
                || periods.pre().start() == null
                || periods.regular().start() == null
                || periods.regular().end() == null
                || periods.post() == null
                || periods.post().end() == null) {
            return null;
        }
        return new SessionTimes(
                Instant.ofEpochSecond(periods.pre().start()),
                Instant.ofEpochSecond(periods.regular().start()),
                Instant.ofEpochSecond(periods.regular().end()),
                Instant.ofEpochSecond(periods.post().end()));
    }

    /** 그 기간의 일봉. 값이 빈 날은 뺀다. 가격은 야후가 분할을 반영해 준 값이다. */
    @Override
    public List<DailyBar> fetchDailyBars(Instrument instrument, LocalDate from, LocalDate to) {
        String symbol = symbolOf(instrument);
        YahooDailyResponse response = call(() -> restClient
                .get()
                .uri(
                        DAILY_URL,
                        symbol,
                        from.atStartOfDay(Zone.KST.zoneId()).toEpochSecond(),
                        to.plusDays(1).atStartOfDay(Zone.KST.zoneId()).toEpochSecond())
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .retrieve()
                .body(YahooDailyResponse.class));
        return toDailyBars(symbol, response);
    }

    static List<DailyBar> toDailyBars(String symbol, YahooDailyResponse response) {
        if (response == null
                || response.chart() == null
                || response.chart().result() == null
                || response.chart().result().isEmpty()) {
            throw new IllegalStateException("야후 응답에 일봉이 없습니다: " + symbol);
        }
        YahooDailyResponse.Result result = response.chart().result().getFirst();
        if (result.timestamp() == null
                || result.indicators() == null
                || result.indicators().quote() == null
                || result.indicators().quote().isEmpty()) {
            throw new IllegalStateException("야후 응답에 일봉이 없습니다: " + symbol);
        }
        YahooDailyResponse.Quote quote = result.indicators().quote().getFirst();
        ZoneId zone = exchangeZoneOf(result.meta());
        List<DailyBar> bars = new ArrayList<>();
        for (int index = 0; index < result.timestamp().size(); index++) {
            Double close = quote.close().get(index);
            // 종가가 없는 봉은 뺀다. 시가·고가·저가만 비어 있는 봉은 종가로 채워 살린다 — 종목 수집은 종가만 쓰는데 그런 봉까지 버리면
            // 그 종목이 하루 빠지거나 전일 종가가 이틀 전으로 밀려 등락률이 틀어진다. 지수 일봉도 종가만 쓰므로 채운 시가·고가·저가는 쓰이지 않는다.
            if (close == null || close <= 0) {
                continue;
            }
            Double open = valueOrClose(quote.open().get(index), close);
            Double high = valueOrClose(quote.high().get(index), close);
            Double low = valueOrClose(quote.low().get(index), close);
            Long volume = quote.volume() == null ? null : quote.volume().get(index);
            bars.add(new DailyBar(
                    Instant.ofEpochSecond(result.timestamp().get(index))
                            .atZone(zone)
                            .toLocalDate(),
                    BigDecimal.valueOf(open),
                    BigDecimal.valueOf(high),
                    BigDecimal.valueOf(low),
                    BigDecimal.valueOf(close),
                    volume == null ? 0 : volume));
        }
        attachSplit(bars, latestSplitOf(result.events(), zone));
        return bars;
    }

    private static Split latestSplitOf(YahooDailyResponse.Events events, ZoneId zone) {
        if (events == null || events.splits() == null) {
            return null;
        }
        return events.splits().values().stream()
                .filter(split -> split.date() != null
                        && split.numerator() != null
                        && split.denominator() != null
                        && split.numerator() > 0
                        && split.denominator() > 0)
                .max(Comparator.comparing(YahooDailyResponse.Split::date))
                .map(split -> new Split(
                        Instant.ofEpochSecond(split.date()).atZone(zone).toLocalDate(),
                        BigDecimal.valueOf(split.denominator())
                                .divide(BigDecimal.valueOf(split.numerator()), MathContext.DECIMAL64)))
                .orElse(null);
    }

    private static void attachSplit(List<DailyBar> bars, Split split) {
        if (split == null || bars.isEmpty()) {
            return;
        }
        int target = bars.size() - 1;
        for (int index = 0; index < bars.size(); index++) {
            if (bars.get(index).date().isBefore(split.date()) == false) {
                target = index;
                break;
            }
        }
        DailyBar bar = bars.get(target);
        bars.set(target, new DailyBar(bar.date(), bar.open(), bar.high(), bar.low(), bar.close(), bar.volume(), split));
    }

    /**
     * 일봉 날짜를 읽는 시간대. 응답의 거래소 시간대를 쓰고, 없으면 한국 시간이다.
     * 야후는 보통 일봉을 장 시작 시각(미국 14:30Z, 한국 날짜와 같음)으로 찍지만, 조기 마감일처럼 마지막 체결·마감 시각(18:00Z)으로
     * 찍을 때가 있다. 그 시각은 한국 달력으로 다음 날이라 그날 봉을 못 찾아 종가와 지수가 저장되지 않았다(2026-11-27).
     * 거래소 달력으로 읽으면 두 경우 모두 같은 거래일이다(도쿄는 거래소와 한국 시간이 같다).
     */
    static ZoneId exchangeZoneOf(YahooDailyResponse.Meta meta) {
        return zoneOf(meta == null ? null : meta.exchangeTimezoneName());
    }

    private static ZoneId zoneOf(String exchangeTimezoneName) {
        if (exchangeTimezoneName == null) {
            return Zone.KST.zoneId();
        }
        try {
            return ZoneId.of(exchangeTimezoneName);
        } catch (java.time.DateTimeException invalid) {
            return Zone.KST.zoneId();
        }
    }

    /**
     * 야후의 가장 최근 시가총액과 그 날짜. 차트 주소에 없어 재무 시계열 주소에서 받는다.
     * 2026-12 야후가 시가총액 기록(trailingMarketCap)을 모든 종목에서 비워 주기 시작해 새로 편입한 종목(LNG·ROIV)을 저장하지 못했다.
     * 그때는 같은 응답의 분기 말 주식 수에 그날(휴장이면 앞 거래일) 종가를 곱한다.
     */
    @Override
    public MarketValue fetchMarketValue(Instrument instrument, LocalDate from, LocalDate to) {
        String symbol = symbolOf(instrument);
        Map<String, Object> body = call(() -> restClient
                .get()
                .uri(
                        MARKET_VALUE_URL,
                        symbol,
                        from.atStartOfDay(Zone.KST.zoneId()).toEpochSecond(),
                        to.plusDays(1).atStartOfDay(Zone.KST.zoneId()).toEpochSecond())
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
        String stockCode = labelOf(instrument);
        // 예탁증서는 야후 주식 수가 본국 주식 기준이라 그대로 곱하면 시가총액이 몇 배로 부푼다(TSM 5배). 시가총액 기록도 본국 통화일 수 있어 쓰지 않는다.
        boolean isReceipt = instrument.sharesPerUnit().compareTo(BigDecimal.ONE) != 0;
        MarketValue reported = latestPoint(stockCode, body, MARKET_VALUE_TYPE);
        if (reported != null && isReceipt == false) {
            return reported;
        }
        MarketValue shares = latestPoint(stockCode, body, SHARES_TYPE);
        if (shares == null) {
            throw new IllegalStateException("야후 시가총액이 없습니다: " + stockCode);
        }
        // 끝을 주식 수 날짜로 자르지 않는다. 그 뒤에 상장한 종목(2026-11-19 ANT, 주식 수는 09-30)은 그 구간에 시세가 없어 야후가 400을 준다.
        List<DailyBar> bars = fetchDailyBars(instrument, shares.date().minusDays(SHARES_CLOSE_LOOKBACK_DAYS), to);
        return marketValueFromShares(instrument, shares, bars);
    }

    /**
     * 주식 수 기록 날짜 이전의 마지막 거래일 종가로 시가총액을 낸다. 기록 날짜 뒤에 상장해 앞선 종가가 없으면 상장 첫 종가를 쓴다. 쓴 종가의
     * 날짜가 MarketValue의 날짜다.
     */
    static MarketValue marketValueFromShares(Instrument instrument, MarketValue shares, List<DailyBar> bars) {
        DailyBar last = null;
        DailyBar firstAfter = null;
        for (DailyBar bar : bars) {
            if (bar.date().isAfter(shares.date())) {
                if (firstAfter == null || bar.date().isBefore(firstAfter.date())) {
                    firstAfter = bar;
                }
            } else if (last == null || bar.date().isAfter(last.date())) {
                last = bar;
            }
        }
        DailyBar base = last == null ? firstAfter : last;
        if (base == null) {
            throw new IllegalStateException("야후 주식 수 날짜의 종가가 없습니다: " + labelOf(instrument));
        }
        BigDecimal value = shares.value().multiply(base.close());
        return new MarketValue(base.date(), value.divide(instrument.sharesPerUnit(), 0, RoundingMode.HALF_UP));
    }

    /** 재무 시계열 응답에서 type 항목의 가장 최근 양수 값. 항목이 없거나 비어 있으면 null이다. */
    @SuppressWarnings("unchecked")
    static MarketValue latestPoint(String stockCode, Map<String, Object> body, String type) {
        try {
            Map<String, Object> series = (Map<String, Object>) body.get("timeseries");
            List<Map<String, Object>> results = (List<Map<String, Object>>) series.get("result");
            MarketValue latest = null;
            for (Map<String, Object> result : results) {
                List<Map<String, Object>> points = (List<Map<String, Object>>) result.get(type);
                if (points == null) {
                    continue;
                }
                for (Map<String, Object> point : points) {
                    if (point == null) {
                        continue;
                    }
                    LocalDate date = LocalDate.parse(String.valueOf(point.get("asOfDate")));
                    Map<String, Object> reported = (Map<String, Object>) point.get("reportedValue");
                    BigDecimal value = new BigDecimal(String.valueOf(reported.get("raw")));
                    if (value.signum() > 0 && (latest == null || date.isAfter(latest.date()))) {
                        latest = new MarketValue(date, value);
                    }
                }
            }
            return latest;
        } catch (ClassCastException | NullPointerException | NumberFormatException | DateTimeException e) {
            throw new IllegalStateException("야후 시가총액 응답이 비정상입니다: " + stockCode);
        }
    }

    private static Double valueOrClose(Double value, Double close) {
        return value == null || value <= 0 ? close : value;
    }
}
