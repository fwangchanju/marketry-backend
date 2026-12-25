package kr.co.marketry.domain.stock.collector;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuote;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuoteId;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import kr.co.marketry.domain.stock.repository.OverseasIndexQuoteRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.service.OverseasSplitAdjuster;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 일본 시세를 야후에서 받아 저장한다. 마지막 시세에 있는 종목을 그대로 받아 같은 종목 구성을 유지한다.
 *
 * <p>차트 응답에 시가총액이 없어 마지막 시세의 시가총액을 가격 변화만큼 늘리거나 줄인다. 받지 못한 종목은 마지막 값을 그대로
 * 둔다. 받은 종목이 너무 적거나 야후가 호출을 제한하면 저장하지 않아 화면은 직전 시세를 유지한다.
 */
@Slf4j
@Component
public class JapanQuoteCollector {
    static final String MARKET = "JAPAN";
    static final String INDEX_MARKET = "NIKKEI225";
    static final double MIN_SUCCESS_RATIO = 0.9;
    private static final Duration REQUEST_INTERVAL = Duration.ofMillis(200);
    // 시가를 종목별로 받는 회차당 최대 종목 수. 시세가 약 20분 늦게 와서 첫 저장이 09:25 무렵이고, 505종목은 그 뒤 6회차(약 30분) 안에 다 받는다.
    static final int OPEN_FETCHES_PER_RUN = 100;
    private static final LocalTime CLOSE_TIME = LocalTime.of(15, 30);
    // 전일 종가 줄을 찾을 때 거슬러 볼 날 수. 주말·연휴를 건너도 마지막 거래일이 들어오게 넉넉히 본다.
    private static final int CLOSE_LOOKBACK_DAYS = 10;
    private static final int SNAPSHOT_GRID_MINUTES = 5;
    private static final int PRICE_SCALE = 2;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);

    private final QuoteSource client;
    private final OverseasStockQuoteRepository repository;
    private final OverseasIndexQuoteRepository indexQuotes;
    private final OverseasStockDailyRepository dailies;
    private final OverseasSplitAdjuster splitAdjuster;
    private final Consumer<Duration> sleeper;

    @Autowired
    public JapanQuoteCollector(
            QuoteSources sources,
            OverseasStockQuoteRepository repository,
            OverseasIndexQuoteRepository indexQuotes,
            OverseasStockDailyRepository dailies,
            OverseasSplitAdjuster splitAdjuster) {
        this(sources, repository, indexQuotes, dailies, splitAdjuster, JapanQuoteCollector::sleep);
    }

    JapanQuoteCollector(
            QuoteSources sources,
            OverseasStockQuoteRepository repository,
            OverseasIndexQuoteRepository indexQuotes,
            OverseasStockDailyRepository dailies,
            OverseasSplitAdjuster splitAdjuster,
            Consumer<Duration> sleeper) {
        this.client = sources.of(Country.JP);
        this.repository = repository;
        this.indexQuotes = indexQuotes;
        this.dailies = dailies;
        this.splitAdjuster = splitAdjuster;
        this.sleeper = sleeper;
    }

    public Result collect() {
        return collect(KstClock.now().toLocalDate());
    }

    Result collect(LocalDate collectionDate) {
        LocalDateTime lastSnapshotTime = repository
                .findFirstByIdMarketOrderByIdSnapshotTimeDesc(MARKET)
                .map(quote -> quote.getId().getSnapshotTime())
                .orElse(null);
        if (lastSnapshotTime == null) {
            return Result.skipped("기준이 될 일본 시세가 없습니다", 0, 0, 0, 0);
        }

        List<OverseasStockQuote> lastQuotes = repository.findAllByIdMarketAndIdSnapshotTime(MARKET, lastSnapshotTime);
        List<Fetched> fetched = fetchAll(lastQuotes);
        long successCount =
                fetched.stream().filter(item -> item.quote() != null).count();
        boolean firstOfDay = lastSnapshotTime.toLocalDate().isBefore(collectionDate);
        int todayQuoteCount = (int) fetched.stream()
                .filter(item -> isTodayQuote(item, collectionDate, firstOfDay))
                .count();
        int otherDateQuoteCount = (int) successCount - todayQuoteCount;
        int failureCount = fetched.size() - (int) successCount;
        if (successCount < lastQuotes.size() * MIN_SUCCESS_RATIO) {
            return Result.skipped(
                    TOO_FEW_REASON + ": " + successCount + "/" + lastQuotes.size(),
                    todayQuoteCount,
                    otherDateQuoteCount,
                    failureCount,
                    lastQuotes.size());
        }

        LocalDateTime snapshotTime = snapshotTimeOf(fetched);
        if (snapshotTime.isAfter(lastSnapshotTime) == false
                && isUnverifiedClose(snapshotTime, collectionDate, lastQuotes) == false) {
            return Result.skipped("새 시세가 없습니다", todayQuoteCount, otherDateQuoteCount, failureCount, lastQuotes.size());
        }
        // 개장 직후에는 야후가 종목마다 오늘 시세를 늦게 준다. 일부만 왔을 때 저장하면 나머지 종목이 어제 값으로 들어가
        // 첫 시세가 반쪽이 된다(2026-11-26 확인: 첫 회차에 225종목 중 224~225종목이 어제 값인 날이 많았다).
        // 오늘 시세가 90%에 못 미치면 저장하지 않고 다음 회차(5분 뒤)를 기다린다. 거래 정지 등으로 남는 몇 종목은 마지막 값을 쓴다.
        if (todayQuoteCount < lastQuotes.size() * MIN_SUCCESS_RATIO) {
            return Result.skipped(
                    WAITING_TODAY_REASON + ": " + todayQuoteCount + "/" + lastQuotes.size(),
                    todayQuoteCount,
                    otherDateQuoteCount,
                    failureCount,
                    lastQuotes.size());
        }

        Map<String, OverseasStockQuote> closeByCode = previousCloseRows(collectionDate);
        if (adjustSplits(fetched, closeByCode, collectionDate)) {
            closeByCode = previousCloseRows(collectionDate);
            Map<String, OverseasStockQuote> reloaded = new HashMap<>();
            repository
                    .findAllByIdMarketAndIdSnapshotTime(MARKET, lastSnapshotTime)
                    .forEach(quote -> reloaded.put(quote.getId().getStockCode(), quote));
            fetched = fetched.stream()
                    .map(item -> new Fetched(
                            reloaded.getOrDefault(item.last().getId().getStockCode(), item.last()), item.quote()))
                    .toList();
        }
        List<OverseasStockQuote> quotes = toQuotes(fetched, closeByCode, snapshotTime);
        repository.saveAll(quotes);
        saveTodayCandles(fetched, collectionDate, firstOfDay);
        String indexFailure = saveIndexQuote(snapshotTime);
        return new Result(
                true,
                snapshotTime,
                (int) successCount,
                quotes.size(),
                todayQuoteCount,
                otherDateQuoteCount,
                failureCount,
                indexFailure);
    }

    /**
     * 닛케이 225 지수의 지금 값을 종목 시세와 같은 시각으로 저장한다. 종목 시세를 먼저 저장한 뒤에 하며, 지수를 받지 못해도 종목 시세는
     * 그대로 둔다. 그 시각의 지수가 없으면 그래프가 지수 막대만 만들지 않는다.
     */
    /** 실패하면 사유를 돌려주고, 저장에 성공하면 null을 돌려준다. */
    private String saveIndexQuote(LocalDateTime snapshotTime) {
        try {
            QuoteSource.Quote quote = client.fetchQuote(Instrument.index(Country.JP));
            if (quote == null) {
                log.warn("[일본지수] 지수 값을 받지 못했습니다: {}", snapshotTime);
                return "지수 값을 받지 못함";
            }
            BigDecimal value = quote.currentPrice().setScale(PRICE_SCALE, RoundingMode.HALF_UP);
            BigDecimal previousClose = quote.previousClose().setScale(PRICE_SCALE, RoundingMode.HALF_UP);
            indexQuotes.save(OverseasIndexQuote.create(
                    new OverseasIndexQuoteId(INDEX_MARKET, snapshotTime),
                    value,
                    previousClose,
                    changeRateOf(value, previousClose)));
            return null;
        } catch (RuntimeException failure) {
            log.warn("[일본지수] 지수 저장 실패: {} {}", snapshotTime, failure.getMessage());
            return "지수 저장 실패: " + QuoteFetchException.reasonOf(failure);
        }
    }

    // 20종목씩 묶어 받는다(2026-11-27, 종목마다 부르던 225번을 12번으로). 야후가 호출을 제한하면(429) 나머지 묶음은 부르지 않는다.
    // 응답에 없는 종목은 받지 못한 것으로 다룬다.
    private List<Fetched> fetchAll(List<OverseasStockQuote> lastQuotes) {
        List<Fetched> fetched = new ArrayList<>(lastQuotes.size());
        boolean limited = false;
        for (int start = 0; start < lastQuotes.size(); start += client.maxBatchSize()) {
            List<OverseasStockQuote> batch =
                    lastQuotes.subList(start, Math.min(lastQuotes.size(), start + client.maxBatchSize()));
            Map<String, QuoteSource.Quote> quotes = Map.of();
            if (limited == false) {
                try {
                    quotes = client.fetchLatestQuotes(batch.stream()
                            .map(last ->
                                    Instrument.stock(Country.JP, last.getId().getStockCode()))
                            .toList());
                } catch (QuoteFetchException failure) {
                    limited = failure.rateLimited();
                    log.warn(
                            "[일본시세] 묶음 조회 실패: status={} | context : {}",
                            failure.status(),
                            batch.getFirst().getId().getStockCode());
                } catch (RuntimeException failure) {
                    log.warn(
                            "[일본시세] 묶음 조회 실패: {} | context : {}",
                            failure.getMessage(),
                            batch.getFirst().getId().getStockCode());
                }
                sleeper.accept(REQUEST_INTERVAL);
            }
            for (OverseasStockQuote last : batch) {
                fetched.add(new Fetched(last, quotes.get(last.getId().getStockCode())));
            }
        }
        return fetched;
    }

    /**
     * 장중 오늘 일봉을 일봉 표에 덮어쓴다. 차트 임시 봉이 첫 5분 시세 대신 실제 시가·고가·저가·거래량을 쓰게 하려는 것이다.
     *
     * <p>묶음 응답에는 고가·저가·거래량만 있고 시가가 없다(2026-11-27 묶음으로 바꾼 뒤 일봉이 거의 저장되지 않아 차트 시가·거래량이 틀렸다).
     * 시가는 장중에 바뀌지 않으므로, 오늘 일봉 줄이 없는 종목만 종목별 요청으로 시가를 받고(한 회차에 {@value #OPEN_FETCHES_PER_RUN}종목까지),
     * 이미 줄이 있으면 그 시가를 그대로 둔다. 시가를 아직 못 받은 종목은 줄을 만들지 않는다(차트는 5분 시세로 임시 봉을 만든다).
     * 종가 자리는 지금 값이고, 저녁 종가 확인이 같은 줄을 최종값으로 다시 덮어쓴다. 실패해도 시세 저장은 막지 않는다.
     */
    private void saveTodayCandles(List<Fetched> fetched, LocalDate collectionDate, boolean firstOfDay) {
        try {
            Map<String, OverseasStockDaily> saved = new HashMap<>();
            for (OverseasStockDaily daily : dailies.findAllByIdMarketAndIdTradeDate(MARKET, collectionDate)) {
                saved.put(daily.getId().getStockCode(), daily);
            }
            LocalDateTime now = KstClock.now();
            int openFetches = 0;
            boolean limited = false;
            List<OverseasStockDaily> candles = new ArrayList<>();
            for (Fetched item : fetched) {
                if (item.quote() == null
                        || item.quote().today() == null
                        || isTodayQuote(item, collectionDate, firstOfDay) == false) {
                    continue;
                }
                String stockCode = item.last().getId().getStockCode();
                BigDecimal open =
                        saved.containsKey(stockCode) ? saved.get(stockCode).getOpenPrice() : null;
                if (open == null && limited == false && openFetches < OPEN_FETCHES_PER_RUN) {
                    openFetches++;
                    try {
                        open = todayOpenOf(client.fetchQuote(Instrument.stock(Country.JP, stockCode)), collectionDate);
                    } catch (QuoteFetchException failure) {
                        limited = failure.rateLimited();
                        log.warn("[일본시세] 시가 조회 실패: status={} | context : {}", failure.status(), stockCode);
                    } catch (RuntimeException failure) {
                        log.warn("[일본시세] 시가 조회 실패: {} | context : {}", failure.getMessage(), stockCode);
                    }
                    sleeper.accept(REQUEST_INTERVAL);
                }
                if (open == null) {
                    continue;
                }
                QuoteSource.TodayBar today = item.quote().today();
                candles.add(OverseasStockDaily.create(
                        MARKET,
                        stockCode,
                        collectionDate,
                        open.setScale(PRICE_SCALE, RoundingMode.HALF_UP),
                        today.high().setScale(PRICE_SCALE, RoundingMode.HALF_UP),
                        today.low().setScale(PRICE_SCALE, RoundingMode.HALF_UP),
                        item.quote().currentPrice().setScale(PRICE_SCALE, RoundingMode.HALF_UP),
                        today.volume(),
                        now));
            }
            dailies.saveAll(candles);
        } catch (RuntimeException failure) {
            log.warn("[일본시세] 장중 일봉 저장 실패: {}", failure.getClass().getSimpleName());
        }
    }

    /**
     * 종목별 응답의 오늘 시가. 시세가 약 20분 늦게 와서 개장 직후에는 어제 일봉이 마지막 봉으로 올 수 있다. 체결 시각이 오늘이 아니면 쓰지 않고 다음
     * 회차에 다시 받는다. 시가는 한 번 저장하면 다시 받지 않으므로 어제 시가가 하루 종일 남지 않게 막는다.
     */
    private static BigDecimal todayOpenOf(QuoteSource.Quote quote, LocalDate collectionDate) {
        if (quote == null || quote.today() == null) {
            return null;
        }
        boolean today =
                quote.marketTime().atZone(Zone.KST.zoneId()).toLocalDate().equals(collectionDate);
        if (today == false) {
            return null;
        }
        return quote.today().open();
    }

    /**
     * 오늘 시세인지 판단한다. 체결 시각이 오늘이어야 한다.
     *
     * <p>그날 첫 회차에는 값도 본다. 개장 직후 야후가 시각만 오늘 09:00으로 주고 현재가·전일 종가는 어제 응답 그대로 주는
     * 때가 있다(2026-11-27 09:18 회차: 225종목 모두). 현재가와 전일 종가가 어제 마지막 시세와 둘 다 같으면 어제 값으로 본다.
     * 오늘 시세라면 전일 종가가 어제 종가(어제 마지막 현재가)로 넘어와 있어야 한다. 장중 회차는 기준이 오늘 시세라 시각만 본다.
     */
    private static boolean isTodayQuote(Fetched item, LocalDate collectionDate, boolean firstOfDay) {
        if (item.quote() == null) {
            return false;
        }
        boolean todayTime = item.quote()
                .marketTime()
                .atZone(Zone.KST.zoneId())
                .toLocalDate()
                .equals(collectionDate);
        if (todayTime == false || firstOfDay == false) {
            return todayTime;
        }
        boolean samePrice = item.quote().currentPrice().compareTo(item.last().getCurrentPrice()) == 0;
        boolean samePreviousClose =
                item.quote().previousClose().compareTo(item.last().getLastPrice()) == 0;
        return (samePrice && samePreviousClose) == false;
    }

    // 야후의 체결 시각을 5분 단위로 내려 저장한다. 수집 시각을 쓰면 지연된 시세가 최신처럼 보이기 때문이다.
    /**
     * 가장 늦은 체결 시각을 5분 단위로 내린 시각. 마감 동시호가 가격은 야후 15:30 칸에 있어 체결 시각이 15:35로 오지만, 일본 종가는
     * 15:30이므로 그 뒤의 시각은 15:30으로 저장한다. 저녁 종가 확인·전일 종가·날짜별 정리가 모두 15:30을 종가로 본다.
     */
    private static LocalDateTime snapshotTimeOf(List<Fetched> fetched) {
        Instant latest = fetched.stream()
                .filter(item -> item.quote() != null)
                .map(item -> item.quote().marketTime())
                .max(Instant::compareTo)
                .orElseThrow();
        LocalDateTime time = LocalDateTime.ofInstant(latest, Zone.KST.zoneId());
        if (time.toLocalTime().isAfter(CLOSE_TIME)) {
            return time.toLocalDate().atTime(CLOSE_TIME);
        }
        return time.withSecond(0)
                .withNano(0)
                .withMinute(time.getMinute() / SNAPSHOT_GRID_MINUTES * SNAPSHOT_GRID_MINUTES);
    }

    /**
     * 오늘 15:30 시세가 이미 있지만 아직 확인 전인지. 마감 가격이 늦게 온 종목은 마감 직전 가격으로 저장돼 있으므로(2026-12-02 약
     * 150종목) 남은 회차에 다시 덮어쓴다. 저녁에 확인한 종가는 덮어쓰지 않는다.
     */
    private static boolean isUnverifiedClose(
            LocalDateTime snapshotTime, LocalDate collectionDate, List<OverseasStockQuote> lastQuotes) {
        return snapshotTime.equals(collectionDate.atTime(CLOSE_TIME))
                && lastQuotes.stream()
                        .allMatch(quote -> quote.getId().getSnapshotTime().equals(snapshotTime)
                                && Boolean.TRUE.equals(quote.getCloseVerified()) == false);
    }

    private static List<OverseasStockQuote> toQuotes(
            List<Fetched> fetched, Map<String, OverseasStockQuote> closeByCode, LocalDateTime snapshotTime) {
        List<OverseasStockQuote> quotes = new ArrayList<>();
        for (Fetched item : fetched) {
            quotes.add(toQuote(item, closeByCode.get(item.last().getId().getStockCode()), snapshotTime));
        }
        return quotes;
    }

    /** 전일 종가와 크게 벌어진 종목만 일봉을 받아 분할인지 확인하고, 분할이면 앞의 저장값을 고친다. 고친 종목이 있으면 true다. */
    private boolean adjustSplits(List<Fetched> fetched, Map<String, OverseasStockQuote> closeByCode, LocalDate day) {
        boolean adjusted = false;
        for (Fetched item : fetched) {
            String stockCode = item.last().getId().getStockCode();
            OverseasStockQuote close = closeByCode.get(stockCode);
            if (close != null
                    && item.quote() != null
                    && OverseasSplitAdjuster.isJump(
                            close.getCurrentPrice(), item.quote().currentPrice())) {
                try {
                    List<QuoteSource.DailyBar> bars = client.fetchDailyBars(
                            Instrument.stock(Country.JP, stockCode),
                            day.minusDays(OverseasSplitAdjuster.LOOKBACK_DAYS),
                            day);
                    adjusted |= splitAdjuster.adjustPast(MARKET, stockCode, day, bars);
                } catch (RuntimeException failure) {
                    log.warn("[일본시세] 분할 확인 실패: {} | context : {}", QuoteFetchException.reasonOf(failure), stockCode);
                }
                sleeper.accept(REQUEST_INTERVAL);
            }
        }
        return adjusted;
    }

    /**
     * 이 날짜 앞의 가장 최근 15:30 종가 줄. 등락률의 기준(전일 종가)으로 쓴다. 개장 직후 야후의 전일 종가가 하루 전 값(그저께 종가)으로 와서
     * 첫 저장의 등락률이 틀렸다(2026-11-30 09:05: 225종목 중 224종목). 저장된 종가는 저녁 종가 확인이 야후 확정 종가로 맞춰 둔다.
     */
    private Map<String, OverseasStockQuote> previousCloseRows(LocalDate date) {
        Map<String, OverseasStockQuote> rows = new HashMap<>();
        for (int back = 1; back <= CLOSE_LOOKBACK_DAYS && rows.isEmpty(); back++) {
            for (OverseasStockQuote quote : repository.findAllByIdMarketAndIdSnapshotTime(
                    MARKET, date.minusDays(back).atTime(CLOSE_TIME))) {
                rows.put(quote.getId().getStockCode(), quote);
            }
        }
        return rows;
    }

    // 저장된 전일 종가가 있으면 그 값을, 없으면 야후의 전일 종가를 쓴다.
    private static OverseasStockQuote toQuote(Fetched item, OverseasStockQuote close, LocalDateTime snapshotTime) {
        OverseasStockQuote last = item.last();
        OverseasStockQuoteId id = new OverseasStockQuoteId(MARKET, last.getId().getStockCode(), snapshotTime);
        if (item.quote() == null) {
            return OverseasStockQuote.create(
                    id, last.getCurrentPrice(), last.getLastPrice(), last.getChangeRate(), last.getTotalMarketValue());
        }
        BigDecimal price = item.quote().currentPrice().setScale(PRICE_SCALE, RoundingMode.HALF_UP);
        BigDecimal previousClose = close == null ? item.quote().previousClose() : close.getCurrentPrice();
        previousClose = previousClose.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
        return OverseasStockQuote.create(
                id,
                price,
                previousClose,
                changeRateOf(price, previousClose),
                marketValueOf(last.getTotalMarketValue(), last.getCurrentPrice(), price));
    }

    static BigDecimal changeRateOf(BigDecimal price, BigDecimal previousClose) {
        return price.subtract(previousClose).multiply(PERCENT).divide(previousClose, PRICE_SCALE, RoundingMode.HALF_UP);
    }

    static BigDecimal marketValueOf(BigDecimal lastMarketValue, BigDecimal lastPrice, BigDecimal price) {
        return lastMarketValue.multiply(price).divide(lastPrice, 0, RoundingMode.HALF_UP);
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("일본 시세 수집이 중단됐습니다", interrupted);
        }
    }

    private record Fetched(OverseasStockQuote last, QuoteSource.Quote quote) {}

    /** 응답을 받은 종목이 기준보다 적어 저장을 건너뛴 이유 — 야후 요청이 막히거나 실패한 상태다. */
    static final String TOO_FEW_REASON = "받은 종목이 너무 적습니다";

    /** 오늘 시세가 아직 적어 저장을 미룬 이유 — 개장 직후의 정상적인 기다림이라 실패로 세지 않는다. */
    static final String WAITING_TODAY_REASON = "오늘 시세가 아직 적습니다";

    public record Result(
            boolean saved,
            LocalDateTime snapshotTime,
            int successCount,
            int totalCount,
            int todayQuoteCount,
            int otherDateQuoteCount,
            int failureCount,
            String reason) {
        /** 야후 요청이 실패해 저장하지 못했는지. "새 시세가 없습니다"처럼 정상인 건너뜀은 아니다. */
        public boolean fetchFailed() {
            return saved == false && reason != null && reason.startsWith(TOO_FEW_REASON);
        }

        static Result skipped(
                String reason, int todayQuoteCount, int otherDateQuoteCount, int failureCount, int totalCount) {
            return new Result(
                    false,
                    null,
                    todayQuoteCount + otherDateQuoteCount,
                    totalCount,
                    todayQuoteCount,
                    otherDateQuoteCount,
                    failureCount,
                    reason);
        }
    }
}
