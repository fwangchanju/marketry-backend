package kr.co.marketry.domain.view.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.ProtectedGroup;
import kr.co.marketry.domain.mine.service.PublishedClassificationService;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Category;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Classification;
import kr.co.marketry.domain.stock.collector.JapanMarketReference;
import kr.co.marketry.domain.stock.collector.TaiwanStocks;
import kr.co.marketry.domain.stock.collector.UsaConstituents;
import kr.co.marketry.domain.stock.service.JapanStockKoreanNameService;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService.IndexClose;
import kr.co.marketry.domain.stock.service.OverseasIndexQuoteService;
import kr.co.marketry.domain.stock.service.OverseasIndexQuoteService.IndexQuote;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService.Quote;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService.QuoteSnapshot;
import kr.co.marketry.domain.stock.service.UsaStockKoreanNameService;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeIndex;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeMarket;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.MonthLeader;
import kr.co.marketry.domain.view.service.HomeSummaryCalculator.RatedStock;
import kr.co.marketry.domain.view.service.HomeSummaryCalculator.ValueRange;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** HOME의 일본·미국·대만 칸. 그룹과 종목은 그 국가 MAP의 최신 MARKETRY 지도와, 이달 1위는 CALENDAR와 같은 값이다. */
@Component
@RequiredArgsConstructor
class OverseasHomeMarketReader {
    // 지수 종가는 연휴가 끼어도 전 거래일이 들도록 이만큼 앞까지 읽는다.
    private static final int INDEX_LOOKBACK_DAYS = 14;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);
    private static final int RATE_SCALE = 6;
    private static final LocalTime USA_PREMARKET_START = LocalTime.of(4, 0);
    private static final LocalTime USA_REGULAR_START = LocalTime.of(9, 30);

    private final OverseasStockQuoteService quoteService;
    private final PublishedClassificationService classificationService;
    private final OverseasIndexQuoteService indexQuoteService;
    private final OverseasIndexCloseService indexCloseService;
    private final JapanStockKoreanNameService japanNameService;
    private final UsaStockKoreanNameService usaNameService;
    private final UsaConstituents usaConstituents;
    private final TaiwanStocks taiwanStocks;
    private final HomePastRateCache pastRateCache;

    HomeMarket read(ClassificationMarket market, HomeSummarySettings settings, LocalDateTime now) {
        QuoteSnapshot live = quoteService.findQuotes(market.name(), null);
        if (live.snapshotTime() == null) {
            return HomeMarket.empty(market);
        }
        List<LocalDateTime> times = quoteService.findSnapshotTimes(market.name());
        StockGroups stockGroups = loadStockGroups(market);
        Map<String, List<RatedStock>> mapStocks =
                stockGroups.classify(findMapQuotes(market, live, times, now.toLocalDate()));
        ValueRange range = settings.overseasRange(market, mapStocks.values());
        return new HomeMarket(
                market,
                live.snapshotTime(),
                List.of(findIndex(market, live.snapshotTime(), times)),
                HomeSummaryCalculator.addLinks(
                        HomeSummaryCalculator.createGroups(
                                mapStocks, range, settings.averageMode(), settings.boxSizeRatio()),
                        settings.linkByGroup(market, stockGroups.stableKeyByGroup())),
                HomeSummaryCalculator.findRisers(mapStocks, range),
                HomeSummaryCalculator.findFallers(mapStocks, range),
                findMonthLeader(market, live, times, stockGroups, settings));
    }

    private StockGroups loadStockGroups(ClassificationMarket market) {
        Map<String, String> stableKeyByGroup = classificationService.findCategories(market).stream()
                .filter(category -> category.parentId() == null)
                .collect(Collectors.toMap(Category::name, category -> String.valueOf(category.stableKey())));
        return new StockGroups(
                findScreenCodes(market),
                stableKeyByGroup,
                classificationService.findClassifications(market),
                findNames(market));
    }

    /** 시세는 화면 밖 종목까지 받으므로 화면에 보이는 종목만 남긴다. */
    private Set<String> findScreenCodes(ClassificationMarket market) {
        return switch (market) {
            case JAPAN -> JapanMarketReference.screenNames().keySet();
            case USA ->
                usaConstituents.top().stream()
                        .map(UsaConstituents.Constituent::symbol)
                        .collect(Collectors.toSet());
            case TAIWAN ->
                taiwanStocks.top().stream().map(TaiwanStocks.Stock::code).collect(Collectors.toSet());
            case KOREA -> throw new IllegalArgumentException("한국은 KoreaHomeMarketReader가 읽는다");
        };
    }

    private Map<String, String> findNames(ClassificationMarket market) {
        return switch (market) {
            case JAPAN -> findJapanNames();
            case USA -> usaNameService.findAll();
            case TAIWAN ->
                taiwanStocks.all().stream()
                        .collect(Collectors.toMap(TaiwanStocks.Stock::code, TaiwanStocks.Stock::nameKo));
            case KOREA -> throw new IllegalArgumentException("한국은 KoreaHomeMarketReader가 읽는다");
        };
    }

    /** 관리자가 정한 이름이 먼저고, 없으면 종목 목록에 적힌 처음 이름이다. */
    private Map<String, String> findJapanNames() {
        Map<String, String> names = new HashMap<>(JapanMarketReference.screenNames());
        names.putAll(japanNameService.findAll());
        return names;
    }

    /** 일본 MAP은 오늘 시세에서 아직 전일 종가 그대로인 종목을 뺀다. 다른 국가는 시세 그대로다. */
    private List<Quote> findMapQuotes(
            ClassificationMarket market, QuoteSnapshot live, List<LocalDateTime> times, LocalDate today) {
        LocalDate liveDate = live.snapshotTime().toLocalDate();
        if (market != ClassificationMarket.JAPAN || liveDate.equals(today) == false) {
            return live.quotes();
        }
        LocalDateTime previousClose =
                quoteService.findPreviousTradingDay(market.name(), liveDate).atTime(closeTime(market));
        if (times.contains(previousClose) == false) {
            return live.quotes();
        }
        Map<String, Quote> previousByCode = quoteService.findQuotes(market.name(), previousClose).quotes().stream()
                .filter(quote -> Boolean.TRUE.equals(quote.closeVerified()))
                .collect(Collectors.toMap(Quote::stockCode, Function.identity()));
        return live.quotes().stream()
                .filter(quote -> isSameAsPreviousClose(quote, previousByCode.get(quote.stockCode())) == false)
                .toList();
    }

    private static boolean isSameAsPreviousClose(Quote quote, Quote previous) {
        if (previous == null
                || (quote.changeRate().signum() == 0 && previous.changeRate().signum() == 0)) {
            return false;
        }
        return quote.currentPrice().compareTo(previous.currentPrice()) == 0
                && quote.changeRate().compareTo(previous.changeRate()) == 0;
    }

    private HomeIndex findIndex(ClassificationMarket market, LocalDateTime snapshotTime, List<LocalDateTime> times) {
        String name = indexName(market);
        if (isUsaPremarket(market, snapshotTime)) {
            return new HomeIndex(name, null);
        }
        LocalDate date = snapshotTime.toLocalDate();
        BigDecimal closeRate = findIndexCloseRate(market, date, times);
        // 대만은 마감 칸이면 장중 값 대신 거래소 종가를 쓴다.
        if (market == ClassificationMarket.TAIWAN
                && closeRate != null
                && snapshotTime.toLocalTime().equals(closeTime(market))) {
            return new HomeIndex(name, closeRate);
        }
        return new HomeIndex(
                name,
                indexQuoteService.findQuotes(indexMarket(market), date).stream()
                        .filter(quote -> quote.snapshotTime().equals(snapshotTime))
                        .findFirst()
                        .map(IndexQuote::changeRate)
                        .orElse(closeRate));
    }

    /** 바로 앞 거래일 종가 대비 등락률. 앞 거래일 종가가 빠져 있으면 더 앞 날짜로 대신하지 않고 null이다. */
    private BigDecimal findIndexCloseRate(ClassificationMarket market, LocalDate date, List<LocalDateTime> times) {
        Optional<LocalDate> previousDate = times.stream()
                .map(LocalDateTime::toLocalDate)
                .filter(day -> day.isBefore(date))
                .max(LocalDate::compareTo);
        Map<LocalDate, IndexClose> closeByDate =
                indexCloseService.findCloses(indexMarket(market), date.minusDays(INDEX_LOOKBACK_DAYS), date).stream()
                        .collect(Collectors.toMap(IndexClose::date, Function.identity()));
        IndexClose previous = previousDate.map(closeByDate::get).orElse(null);
        IndexClose current = closeByDate.get(date);
        if (previous == null || current == null) {
            return null;
        }
        return current.close()
                .subtract(previous.close())
                .multiply(PERCENT)
                .divide(previous.close(), RATE_SCALE, RoundingMode.HALF_UP);
    }

    private MonthLeader findMonthLeader(
            ClassificationMarket market,
            QuoteSnapshot live,
            List<LocalDateTime> times,
            StockGroups stockGroups,
            HomeSummarySettings settings) {
        LocalDateTime liveTime = live.snapshotTime();
        YearMonth month = YearMonth.from(liveTime);
        List<LocalDateTime> closeTimes = findCloseTimes(market, month, liveTime, times);
        boolean needsLive = closeTimes.stream().noneMatch(time -> isSameDate(time, liveTime))
                && isUsaPremarket(market, liveTime) == false;
        boolean isLiveClosed = liveTime.toLocalTime().isBefore(closeTime(market)) == false;
        if (closeTimes.isEmpty() && isLiveClosed == false) {
            // 월초에 그달 마감이 아직 없으면 지난달을 보인다.
            month = month.minusMonths(1);
            closeTimes = findCloseTimes(market, month, liveTime, times);
            needsLive = false;
        }
        List<LocalDateTime> pastTimes = closeTimes;
        List<Map<String, BigDecimal>> rates = new ArrayList<>(pastRateCache.get(
                market, pastTimes, settings, () -> loadRates(market, pastTimes, stockGroups, settings)));
        if (needsLive) {
            rates.add(findRates(market, live.quotes(), stockGroups, settings));
        }
        return HomeSummaryCalculator.findMonthLeader(month, rates);
    }

    /** 그 달 날짜마다 마지막 시각. 미국은 애프터마켓이 뒤에 있어 16:00 종가 줄이 있으면 그 줄이다. 종가가 나오기 전의 최신 날짜는 뺀다. */
    private static List<LocalDateTime> findCloseTimes(
            ClassificationMarket market, YearMonth month, LocalDateTime liveTime, List<LocalDateTime> times) {
        Map<LocalDate, LocalDateTime> closeByDate = new TreeMap<>();
        for (LocalDateTime time : times) {
            if (YearMonth.from(time).equals(month)) {
                closeByDate.merge(time.toLocalDate(), time, (previous, next) -> pickCloseTime(market, previous, next));
            }
        }
        return closeByDate.values().stream()
                .filter(time -> isSameDate(time, liveTime) == false || isUsaCloseRow(market, time))
                .toList();
    }

    private static LocalDateTime pickCloseTime(
            ClassificationMarket market, LocalDateTime previous, LocalDateTime next) {
        if (isUsaCloseRow(market, previous)) {
            return previous;
        }
        return next.isAfter(previous) ? next : previous;
    }

    private List<Map<String, BigDecimal>> loadRates(
            ClassificationMarket market,
            List<LocalDateTime> closeTimes,
            StockGroups stockGroups,
            HomeSummarySettings settings) {
        Map<LocalDateTime, List<Quote>> quotesByTime =
                quoteService.findQuotesByTime(market.name(), closeTimes, stockGroups.screenCodes());
        return closeTimes.stream()
                .map(time -> findRates(market, quotesByTime.getOrDefault(time, List.of()), stockGroups, settings))
                .toList();
    }

    /** 종목 범위는 그날의 시가총액 순위로 정한다. */
    private static Map<String, BigDecimal> findRates(
            ClassificationMarket market, List<Quote> quotes, StockGroups stockGroups, HomeSummarySettings settings) {
        Map<String, List<RatedStock>> stocksByGroup = stockGroups.classify(quotes);
        return HomeSummaryCalculator.rateByGroup(
                stocksByGroup, settings.overseasRange(market, stocksByGroup.values()), settings.averageMode());
    }

    private static boolean isSameDate(LocalDateTime time, LocalDateTime other) {
        return time.toLocalDate().equals(other.toLocalDate());
    }

    private static boolean isUsaCloseRow(ClassificationMarket market, LocalDateTime time) {
        return market == ClassificationMarket.USA && time.toLocalTime().equals(closeTime(market));
    }

    private static boolean isUsaPremarket(ClassificationMarket market, LocalDateTime time) {
        LocalTime clock = time.toLocalTime();
        return market == ClassificationMarket.USA
                && clock.isBefore(USA_PREMARKET_START) == false
                && clock.isBefore(USA_REGULAR_START);
    }

    private static LocalTime closeTime(ClassificationMarket market) {
        return switch (market) {
            case JAPAN, KOREA -> LocalTime.of(15, 30);
            case USA -> LocalTime.of(16, 0);
            case TAIWAN -> LocalTime.of(13, 30);
        };
    }

    private static String indexMarket(ClassificationMarket market) {
        return switch (market) {
            case JAPAN -> "NIKKEI225";
            case USA -> "SP500";
            case TAIWAN -> "TAIEX";
            case KOREA -> throw new IllegalArgumentException("한국은 KoreaHomeMarketReader가 읽는다");
        };
    }

    private static String indexName(ClassificationMarket market) {
        return switch (market) {
            case JAPAN -> "닛케이";
            case USA -> "S&P 500";
            case TAIWAN -> "대만 가권";
            case KOREA -> throw new IllegalArgumentException("한국은 KoreaHomeMarketReader가 읽는다");
        };
    }

    /** 화면에 보이는 종목의 대분류와 이름. */
    private record StockGroups(
            Set<String> screenCodes,
            Map<String, String> stableKeyByGroup,
            Map<String, Classification> classifications,
            Map<String, String> names) {

        /** 대분류가 없거나 목록에 없는 종목은 지도처럼 미분류에 넣는다. */
        Map<String, List<RatedStock>> classify(List<Quote> quotes) {
            Map<String, List<RatedStock>> stocksByGroup = new HashMap<>();
            for (Quote quote : quotes) {
                if (screenCodes.contains(quote.stockCode())) {
                    stocksByGroup
                            .computeIfAbsent(findGroupName(quote.stockCode()), name -> new ArrayList<>())
                            .add(toRatedStock(quote));
                }
            }
            return stocksByGroup;
        }

        private String findGroupName(String stockCode) {
            Classification classification = classifications.get(stockCode);
            if (classification != null && stableKeyByGroup.containsKey(classification.sector())) {
                return classification.sector();
            }
            return ProtectedGroup.UNCLASSIFIED.getGroupName();
        }

        private RatedStock toRatedStock(Quote quote) {
            return new RatedStock(
                    quote.stockCode(),
                    names.getOrDefault(quote.stockCode(), quote.stockCode()),
                    quote.changeRate(),
                    baseMarketValue(quote));
        }

        /** 시세의 시가총액은 지금 가격 기준이라 전일 종가 기준으로 바꾼다. */
        private static BigDecimal baseMarketValue(Quote quote) {
            if (quote.lastPrice().signum() <= 0 || quote.currentPrice().signum() <= 0) {
                return quote.totalMarketValue();
            }
            return quote.totalMarketValue()
                    .multiply(quote.lastPrice())
                    .divide(quote.currentPrice(), MathContext.DECIMAL64);
        }
    }
}
