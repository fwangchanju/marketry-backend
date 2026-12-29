package kr.co.marketry.domain.stock.collector;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.collector.UsaConstituents.Constituent;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.service.OverseasSplitAdjuster;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 마감 뒤 늦게 야후 일봉으로 그날 16:00 종가 줄을 확정 종가로 보정하고, 저장 때 빠진 종목을 채운다(일본 {@link JapanCloseReconciler}와 같은 방식).
 *
 * <p>종가 수집은 마감 10분 뒤에 받은 값을 저장해서 야후의 확정 종가와 조금 다를 수 있고(2026-11-25 MMM 189.93 대 189.83), 그때 조회가 실패한
 * 종목은 저장되지 않는다(2026-11-27 HUBB). 확정된 일봉으로 바꿔 쓰면 다음 날 전일 종가 칸도 맞는다.
 * 종가 줄이 아직 없는 날(휴장일 등)은 아무것도 하지 않는다.
 */
@Slf4j
@Component
public class UsaCloseReconciler {
    private static final String MARKET = "USA";
    private static final LocalTime CLOSE_TIME = LocalTime.of(16, 0);
    private static final int MAX_PASSES = 3;
    private static final int LOOKBACK_DAYS = 14;
    private static final int PRICE_SCALE = 2;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);
    private static final Duration REQUEST_INTERVAL = Duration.ofMillis(200);
    private static final Duration RATE_LIMIT_WAIT = Duration.ofSeconds(5);

    private final QuoteSource client;
    private final OverseasStockQuoteRepository repository;
    private final OverseasStockDailyRepository dailies;
    private final UsaConstituents constituents;
    private final OverseasSplitAdjuster splitAdjuster;
    private final Consumer<Duration> sleeper;

    @Autowired
    public UsaCloseReconciler(
            QuoteSources sources,
            OverseasStockQuoteRepository repository,
            OverseasStockDailyRepository dailies,
            UsaConstituents constituents,
            OverseasSplitAdjuster splitAdjuster) {
        this(sources, repository, dailies, constituents, splitAdjuster, UsaCloseReconciler::sleep);
    }

    UsaCloseReconciler(
            QuoteSources sources,
            OverseasStockQuoteRepository repository,
            OverseasStockDailyRepository dailies,
            UsaConstituents constituents,
            OverseasSplitAdjuster splitAdjuster,
            Consumer<Duration> sleeper) {
        this.client = sources.of(Country.US);
        this.repository = repository;
        this.dailies = dailies;
        this.constituents = constituents;
        this.splitAdjuster = splitAdjuster;
        this.sleeper = sleeper;
    }

    public Result reconcile(LocalDate date) {
        LocalDateTime closeTime = date.atTime(CLOSE_TIME);
        Map<String, OverseasStockQuote> saved = new LinkedHashMap<>();
        for (OverseasStockQuote quote : repository.findAllByIdMarketAndIdSnapshotTime(MARKET, closeTime)) {
            saved.put(quote.getId().getStockCode(), quote);
        }
        if (saved.isEmpty()) {
            log.info("[미국 종가 확인] 종가 줄이 없어 건너뜁니다. 날짜={}", date);
            return new Result(0, List.of());
        }
        List<String> pending = new ArrayList<>();
        for (Constituent constituent : constituents.all()) {
            // 그 날짜 뒤에 편입한 종목은 그날 종가가 원래 없다. 목록은 지금 기준이라 지난 날짜를 확인할 때 걸러야 한다
            // (2026-12-18 재확인에 12/21 편입 LNG·ROIV가 미완료로 알려졌다). 편입일은 yyyy-MM-dd라 글자 비교로 순서가 맞다.
            if (constituent.dateAdded().compareTo(date.toString()) > 0) {
                continue;
            }
            OverseasStockQuote quote = saved.get(constituent.symbol());
            if (quote == null || Boolean.TRUE.equals(quote.getCloseVerified()) == false) {
                pending.add(constituent.symbol());
            }
        }
        if (pending.isEmpty()) {
            log.info("[미국 종가 확인] 당일 종가가 이미 확인되어 건너뜁니다. 날짜={}", date);
            return new Result(0, List.of());
        }
        Map<String, OverseasStockQuote> previousClose = previousCloseRows(date);
        LocalDate previousDate = previousCloseDate(date).orElse(null);
        Map<String, OverseasStockQuote> corrected = new LinkedHashMap<>();
        List<OverseasStockDaily> candles = new ArrayList<>();
        for (int pass = 0; pass < MAX_PASSES && pending.isEmpty() == false; pass++) {
            for (String symbol : new ArrayList<>(pending)) {
                try {
                    List<DailyBar> bars = client
                            .fetchDailyBars(Instrument.stock(Country.US, symbol), date.minusDays(LOOKBACK_DAYS), date)
                            .stream()
                            .sorted(Comparator.comparing(DailyBar::date))
                            .toList();
                    DailyBar today = bars.stream()
                            .filter(bar -> bar.date().equals(date))
                            .findFirst()
                            .orElseThrow();
                    DailyBar previous = bars.stream()
                            .filter(bar -> bar.date().isBefore(date))
                            .reduce((a, b) -> b)
                            .orElse(null);
                    OverseasStockQuote base = saved.containsKey(symbol) ? saved.get(symbol) : previousClose.get(symbol);
                    if (base == null) {
                        throw new IllegalStateException("시가총액 기준 없음");
                    }
                    // 분할로 기준 줄의 시가총액을 고쳤으면 고친 값에서 이어 간다.
                    if (adjustSplit(symbol, date, bars)) {
                        base = repository.findById(base.getId()).orElse(base);
                        if (saved.containsKey(symbol)) {
                            saved.put(symbol, base);
                        }
                    }
                    BigDecimal price = today.close().setScale(PRICE_SCALE, RoundingMode.HALF_UP);
                    BigDecimal prior = priorClose(previous, previousDate, saved.get(symbol), base)
                            .setScale(PRICE_SCALE, RoundingMode.HALF_UP);
                    OverseasStockQuote quote = OverseasStockQuote.create(
                            new OverseasStockQuoteId(MARKET, symbol, closeTime),
                            price,
                            prior,
                            price.subtract(prior).multiply(PERCENT).divide(prior, PRICE_SCALE, RoundingMode.HALF_UP),
                            base.getTotalMarketValue()
                                    .multiply(price)
                                    .divide(base.getCurrentPrice(), 0, RoundingMode.HALF_UP));
                    quote.markCloseVerified();
                    candles.add(OverseasStockDaily.create(
                            MARKET,
                            symbol,
                            date,
                            today.open().setScale(PRICE_SCALE, RoundingMode.HALF_UP),
                            today.high().setScale(PRICE_SCALE, RoundingMode.HALF_UP),
                            today.low().setScale(PRICE_SCALE, RoundingMode.HALF_UP),
                            price,
                            today.volume(),
                            KstClock.now()));
                    corrected.put(symbol, quote);
                    pending.remove(symbol);
                } catch (RuntimeException failure) {
                    log.warn(
                            "[미국 종가 확인 실패] 날짜={} 종목={} 회차={} 오류={}",
                            date,
                            symbol,
                            pass + 1,
                            QuoteFetchException.reasonOf(failure));
                    if (failure instanceof QuoteFetchException fetch && fetch.rateLimited()) {
                        if (pass + 1 < MAX_PASSES) {
                            sleeper.accept(RATE_LIMIT_WAIT);
                        }
                        break;
                    }
                }
                sleeper.accept(REQUEST_INTERVAL);
            }
        }
        saveCandles(candles, date);
        // 같은 시각의 종가 줄이 이미 있으므로 성공한 종목만 바꿔도 나머지는 그대로 남는다.
        if (corrected.isEmpty() == false) {
            repository.saveAll(corrected.values());
        }
        return new Result(corrected.size(), List.copyOf(pending));
    }

    /**
     * 전일 종가. 야후가 직전 거래일 일봉을 비워 주면(2026-12-22) 받은 봉 중 마지막 것은 이틀 전 종가라 등락률이 틀린다. 그때는 종가 수집이
     * 저장해 둔 전일 종가를, 그날 줄이 없는 종목은 직전 거래일에 저장한 종가를 쓴다.
     */
    private static BigDecimal priorClose(
            DailyBar previous, LocalDate previousDate, OverseasStockQuote savedToday, OverseasStockQuote base) {
        if (previous != null && (previousDate == null || previous.date().isBefore(previousDate) == false)) {
            return previous.close();
        }
        if (savedToday != null) {
            return savedToday.getLastPrice();
        }
        return base.getCurrentPrice();
    }

    /** 분할이면 앞의 저장값을 고친다. 실패해도 시세 저장은 막지 않는다. */
    private boolean adjustSplit(String symbol, LocalDate date, List<DailyBar> bars) {
        try {
            return splitAdjuster.adjustPast(MARKET, symbol, date, bars);
        } catch (RuntimeException failure) {
            log.warn("[미국 분할 보정 실패] 날짜={} 종목={} 오류={}", date, symbol, QuoteFetchException.reasonOf(failure));
            return false;
        }
    }

    /** 이 날짜 앞의 가장 최근 종가 줄 — 종가 저장 때 빠진 종목의 시가총액을 이어 붙일 기준이다. */
    /**
     * date 앞에서 종가 줄이 있는 가장 가까운 거래일. 주말·휴장일을 건너뛰어 전 거래일 재확인에 쓴다.
     * 야후가 그날 일봉 종가를 비워 주는 종목이 있어(2026-12-17 META 등 약 70종목) 다음 날 한 번 더 확인한다.
     */
    public Optional<LocalDate> previousCloseDate(LocalDate date) {
        return Optional.ofNullable(previousCloseTime(date)).map(LocalDateTime::toLocalDate);
    }

    private LocalDateTime previousCloseTime(LocalDate date) {
        LocalDateTime found = null;
        for (LocalDateTime time : repository.findSnapshotTimes(MARKET)) {
            if (CLOSE_TIME.equals(time.toLocalTime()) && time.toLocalDate().isBefore(date)) {
                if (found == null || time.isAfter(found)) {
                    found = time;
                }
            }
        }
        return found;
    }

    private Map<String, OverseasStockQuote> previousCloseRows(LocalDate date) {
        LocalDateTime found = previousCloseTime(date);
        Map<String, OverseasStockQuote> rows = new LinkedHashMap<>();
        if (found != null) {
            for (OverseasStockQuote quote : repository.findAllByIdMarketAndIdSnapshotTime(MARKET, found)) {
                rows.put(quote.getId().getStockCode(), quote);
            }
        }
        return rows;
    }

    /** 종목 차트에 쓸 일봉을 저장한다. 실패해도 종가 보정은 막지 않는다. */
    private void saveCandles(List<OverseasStockDaily> candles, LocalDate date) {
        try {
            dailies.saveAll(candles);
        } catch (RuntimeException failure) {
            log.warn("[미국 종목 일봉 저장 실패] 날짜={} 오류={}", date, failure.getClass().getSimpleName());
        }
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("미국 종가 확인이 중단됐습니다", interrupted);
        }
    }

    public record Result(int saved, List<String> failures) {}
}
