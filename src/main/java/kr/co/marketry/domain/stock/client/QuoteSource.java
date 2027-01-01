package kr.co.marketry.domain.stock.client;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;

/**
 * 일본·미국·대만(장중) 시세와 환율을 주는 출처의 공통 창구. 수집기는 이 창구만 부르고 어느 출처인지 모른다. 출처는 {@link QuoteSources}가 설정값으로
 * 고른다.
 *
 * <p>새 출처의 연결 코드가 지켜야 할 약속:
 *
 * <ul>
 *   <li>요청과 결과의 종목 코드는 {@link Instrument}의 우리 표기다. 출처 표기로 바꾸고 되돌리는 일은 연결 코드가 한다.
 *   <li>HTTP 오류는 {@link kr.co.marketry.domain.stock.exception.QuoteFetchException}으로 던지고, 호출 제한이면
 *       rateLimited를 켠다. 응답 내용이 비정상이면 그 밖의 예외를 던진다.
 *   <li>묶음 시세({@link #fetchLatestQuotes})의 오늘 일봉에는 시가가 없고, 체결 시각은 마지막 5분 칸의 끝(진행 중이면 지금)이다.
 *   <li>일봉 날짜는 거래소 달력 기준이고 가격은 분할이 반영된 값이다.
 *   <li>{@link #fetchIndexSession}의 정규장 종료 시각은 장이 열리기 전이나 마감 뒤에 다음 거래일의 것일 수 있다(UsaMarketSession이
 *       이를 전제로 마감 시각을 구한다).
 * </ul>
 */
public interface QuoteSource {

    /** 설정값에 쓰는 출처 이름. */
    String sourceName();

    /** {@link #fetchLatestQuotes}와 {@link #fetchIntradayQuotes}가 한 번에 받는 최대 개수. 1 이상. */
    int maxBatchSize();

    /** 하나의 지금 시세와 오늘 일봉(시가 포함). */
    Quote fetchQuote(Instrument instrument);

    /** 여러 종목의 지금 시세. 결과 키는 종목 코드다. 응답에 없거나 값이 비정상인 종목은 빠진다. */
    Map<String, Quote> fetchLatestQuotes(List<Instrument> instruments);

    /** 여러 종목(또는 지수)의 오늘 5분 가격(장 밖 포함)과 전일 종가, 세션 시각. symbol은 Instrument의 code다. */
    List<ExtendedQuote> fetchIntradayQuotes(List<Instrument> instruments);

    /** 여러 대상의 최근 5거래일 5분 가격(장 밖 포함)과 최근 한 달 일봉 종가. symbol은 Instrument의 code다. 응답에 없는 대상은 빠진다. */
    List<RecentPrices> fetchRecentPrices(List<Instrument> instruments);

    /** 그 기간의 일봉. 값이 빈 날은 뺀다. */
    List<DailyBar> fetchDailyBars(Instrument instrument, LocalDate from, LocalDate to);

    /** 그 기간 안의 가장 최근 시가총액과 그 날짜. */
    MarketValue fetchMarketValue(Instrument instrument, LocalDate from, LocalDate to);

    /** 지수의 가장 최근 일봉 날짜와 그날 정규장 종료 시각. */
    IndexSession fetchIndexSession(Instrument instrument);

    /** today는 응답에 든 그날 일봉(시가·고가·저가·거래량). 없거나 값이 비면 null이다. */
    record Quote(BigDecimal currentPrice, BigDecimal previousClose, Instant marketTime, TodayBar today) {
        public Quote(BigDecimal currentPrice, BigDecimal previousClose, Instant marketTime) {
            this(currentPrice, previousClose, marketTime, null);
        }
    }

    /** 오늘 일봉. 묶음 응답에서 온 것은 시가가 없다(open이 null). */
    record TodayBar(BigDecimal open, BigDecimal high, BigDecimal low, long volume) {}

    /** split은 이 기간에 있었던 가장 최근 분할·병합. 분할일 이후 첫 봉(없으면 마지막 봉)에만 있고 나머지는 null이다. */
    record DailyBar(
            LocalDate date,
            BigDecimal open,
            BigDecimal high,
            BigDecimal low,
            BigDecimal close,
            long volume,
            Split split) {
        public DailyBar(
                LocalDate date, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, long volume) {
            this(date, open, high, low, close, volume, null);
        }
    }

    /** 분할·병합. priceFactor는 분할일 앞의 가격에 곱할 비율이다(5대 1 분할이면 0.2). */
    record Split(LocalDate date, BigDecimal priceFactor) {}

    record MarketValue(LocalDate date, BigDecimal value) {}

    record IndexSession(LocalDate latestBarDate, Instant regularEnd) {}

    /** 한 종목의 오늘 5분 가격(장 밖 포함, 시각 순)과 전일 종가, 세션 시각. */
    record ExtendedQuote(
            String symbol, BigDecimal previousClose, SessionTimes sessions, List<PricePoint> prices, TodayBar today) {
        public ExtendedQuote(String symbol, BigDecimal previousClose, SessionTimes sessions, List<PricePoint> prices) {
            this(symbol, previousClose, sessions, prices, null);
        }

        public ExtendedQuote withSymbol(String newSymbol) {
            return new ExtendedQuote(newSymbol, previousClose, sessions, prices, today);
        }
    }

    /** 그날 프리마켓 시작, 정규장 시작·종료, 애프터마켓 종료 시각. */
    record SessionTimes(Instant preStart, Instant regularStart, Instant regularEnd, Instant postEnd) {}

    /** 한 대상의 최근 5분 가격(시각 순)과 거래소 달력 날짜별 종가. 진행 중인 날의 종가는 지금 값이다. */
    record RecentPrices(String symbol, List<PricePoint> prices, NavigableMap<LocalDate, BigDecimal> dailyCloses) {}

    /** 5분 칸의 시작 시각과 그 칸의 마지막 가격. */
    record PricePoint(Instant time, BigDecimal price) {}
}
