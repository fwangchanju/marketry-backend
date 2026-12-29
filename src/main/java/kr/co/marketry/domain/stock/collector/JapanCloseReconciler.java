package kr.co.marketry.domain.stock.collector;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.service.OverseasSplitAdjuster;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 야후 일봉으로 같은 날짜의 15:30 시세를 보정한다. */
@Slf4j
@Component
public class JapanCloseReconciler {
    private static final String MARKET = "JAPAN";
    static final String INDEX_MARKET = "NIKKEI225";
    private static final LocalTime CLOSE_TIME = LocalTime.of(15, 30);
    private static final int MAX_PASSES = 3;
    private final QuoteSource client;
    private final OverseasStockQuoteRepository repository;
    private final MarketIndexDailyRepository indexes;
    private final OverseasStockDailyRepository dailies;
    private final OverseasSplitAdjuster splitAdjuster;
    private final Set<String> expectedStocks;

    @Autowired
    public JapanCloseReconciler(
            QuoteSources sources,
            OverseasStockQuoteRepository repository,
            MarketIndexDailyRepository indexes,
            OverseasStockDailyRepository dailies,
            OverseasSplitAdjuster splitAdjuster) {
        this(sources, repository, indexes, dailies, splitAdjuster, JapanMarketReference.constituentCodes());
    }

    JapanCloseReconciler(
            QuoteSources sources,
            OverseasStockQuoteRepository repository,
            MarketIndexDailyRepository indexes,
            OverseasStockDailyRepository dailies,
            OverseasSplitAdjuster splitAdjuster,
            Set<String> expectedStocks) {
        this.client = sources.of(Country.JP);
        this.repository = repository;
        this.indexes = indexes;
        this.dailies = dailies;
        this.splitAdjuster = splitAdjuster;
        this.expectedStocks = expectedStocks;
    }

    public Result reconcile(LocalDate date) {
        var latest =
                repository.findFirstByIdMarketOrderByIdSnapshotTimeDesc(MARKET).orElse(null);
        if (latest == null || latest.getId().getSnapshotTime().toLocalDate().isAfter(date)) {
            throw new IllegalStateException("일본 종목 기준 시세가 없거나 대상 날짜보다 늦습니다");
        }
        List<OverseasStockQuote> baseline = repository.findAllByIdMarketAndIdSnapshotTime(
                MARKET, latest.getId().getSnapshotTime());
        Set<String> actual = baseline.stream()
                .map(quote -> quote.getId().getStockCode())
                .collect(java.util.stream.Collectors.toSet());
        if (!actual.equals(expectedStocks)) {
            Set<String> missing = new java.util.TreeSet<>(expectedStocks);
            missing.removeAll(actual);
            Set<String> extra = new java.util.TreeSet<>(actual);
            extra.removeAll(expectedStocks);
            return new Result(0, List.of("기준 종목 불일치: 누락=" + missing + " 추가=" + extra));
        }
        if (latest.getId().getSnapshotTime().equals(date.atTime(CLOSE_TIME))
                && baseline.stream().allMatch(quote -> Boolean.TRUE.equals(quote.getCloseVerified()))) {
            log.info("[일본 종가 확인] 당일 종가가 이미 확인되어 건너뜁니다. 날짜={}", date);
            return new Result(0, List.of());
        }

        // 지수 일봉이 없으면 휴장인지 제공 지연인지 판별할 수 없다. 보정하지 않고 알린다.
        boolean tradingDay = false;
        List<DailyBar> indexBars = List.of();
        for (int pass = 0; pass < MAX_PASSES && !tradingDay; pass++) {
            try {
                indexBars = client.fetchDailyBars(Instrument.index(Country.JP), date.minusDays(14), date);
                tradingDay = indexBars.stream().anyMatch(bar -> bar.date().equals(date));
            } catch (RuntimeException failure) {
                log.warn("[일본 지수 일봉 확인 실패] 날짜={} 회차={} 오류={}", date, pass + 1, QuoteFetchException.reasonOf(failure));
            }
            if (!tradingDay && pass + 1 < MAX_PASSES) {
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return new Result(0, List.of("닛케이 일봉 확인 중단"));
                }
            }
        }
        if (!tradingDay) return new Result(0, List.of("닛케이 일봉 없음: 휴장 또는 야후 제공 지연 확인 필요"));
        saveIndexClose(indexBars, date);

        LocalDate previousDate = previousTradingDate(date);
        Map<String, OverseasStockQuote> pending = new LinkedHashMap<>();
        baseline.forEach(quote -> pending.put(quote.getId().getStockCode(), quote));
        Map<String, OverseasStockQuote> corrected = new LinkedHashMap<>();
        List<OverseasStockDaily> candles = new ArrayList<>();
        for (int pass = 0; pass < MAX_PASSES && !pending.isEmpty(); pass++) {
            for (String code : new ArrayList<>(pending.keySet())) {
                try {
                    List<DailyBar> bars =
                            client.fetchDailyBars(Instrument.stock(Country.JP, code), date.minusDays(14), date).stream()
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
                    // 분할로 기준 줄의 시가총액을 고쳤으면 고친 값에서 이어 간다.
                    if (adjustSplit(code, date, bars)) {
                        repository
                                .findById(pending.get(code).getId())
                                .ifPresent(reloaded -> pending.put(code, reloaded));
                    }
                    OverseasStockQuote old = pending.get(code);
                    BigDecimal price = today.close().setScale(2, RoundingMode.HALF_UP);
                    BigDecimal prior =
                            priorClose(previous, previousDate, old, date).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal cap = old.getTotalMarketValue()
                            .multiply(price)
                            .divide(old.getCurrentPrice(), 0, RoundingMode.HALF_UP);
                    OverseasStockQuote quote = OverseasStockQuote.create(
                            new OverseasStockQuoteId(MARKET, code, date.atTime(CLOSE_TIME)),
                            price,
                            prior,
                            price.subtract(prior)
                                    .multiply(BigDecimal.valueOf(100))
                                    .divide(prior, 2, RoundingMode.HALF_UP),
                            cap);
                    quote.markCloseVerified();
                    candles.add(OverseasStockDaily.create(
                            MARKET,
                            code,
                            date,
                            today.open().setScale(2, RoundingMode.HALF_UP),
                            today.high().setScale(2, RoundingMode.HALF_UP),
                            today.low().setScale(2, RoundingMode.HALF_UP),
                            price,
                            today.volume(),
                            KstClock.now()));
                    corrected.put(code, quote);
                    pending.remove(code);
                } catch (RuntimeException failure) {
                    log.warn(
                            "[일본 종가 확인 실패] 날짜={} 종목={} 회차={} 오류={}",
                            date,
                            code,
                            pass + 1,
                            QuoteFetchException.reasonOf(failure));
                    if (failure instanceof QuoteFetchException fetch && fetch.rateLimited()) {
                        try {
                            if (pass + 1 < MAX_PASSES) Thread.sleep(5000);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return new Result(0, List.copyOf(pending.keySet()));
                        }
                        break;
                    }
                }
                try {
                    Thread.sleep(200);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return new Result(0, List.copyOf(pending.keySet()));
                }
            }
        }
        saveCandles(candles, date);
        // 같은 시각의 종목이 이미 있으면 성공 종목만 보정해도 나머지 종목이 유지된다.
        // 새 스냅샷을 만들 때는 일부만 저장하지 않는다. 다음 수집 대상이 누락되기 때문이다.
        if (!pending.isEmpty() && !latest.getId().getSnapshotTime().equals(date.atTime(CLOSE_TIME))) {
            return new Result(0, List.copyOf(pending.keySet()));
        }
        if (corrected.isEmpty()) return new Result(0, List.copyOf(pending.keySet()));
        repository.saveAll(corrected.values());
        return new Result(corrected.size(), List.copyOf(pending.keySet()));
    }

    /** date 앞에서 시세가 저장된 가장 가까운 날. 없으면 null이다. */
    private LocalDate previousTradingDate(LocalDate date) {
        return repository.findSnapshotTimes(MARKET).stream()
                .map(LocalDateTime::toLocalDate)
                .filter(day -> day.isBefore(date))
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    /**
     * 전일 종가. 야후가 직전 거래일 일봉을 비워 주면(미국 2026-12-22) 받은 봉 중 마지막 것은 이틀 전 종가라 등락률이 틀린다. 그때는 장중
     * 수집이 저장해 둔 전일 종가를, 그날 시세가 없으면 직전 거래일에 저장한 종가를 쓴다(미국 {@link UsaCloseReconciler}와 같은 방식).
     */
    private static BigDecimal priorClose(
            DailyBar previous, LocalDate previousDate, OverseasStockQuote old, LocalDate date) {
        if (previous != null && (previousDate == null || previous.date().isBefore(previousDate) == false)) {
            return previous.close();
        }
        if (old.getId().getSnapshotTime().toLocalDate().equals(date)) {
            return old.getLastPrice();
        }
        return old.getCurrentPrice();
    }

    /** 분할이면 앞의 저장값을 고친다. 실패해도 시세 저장은 막지 않는다. */
    private boolean adjustSplit(String code, LocalDate date, List<DailyBar> bars) {
        try {
            return splitAdjuster.adjustPast(MARKET, code, date, bars);
        } catch (RuntimeException failure) {
            log.warn("[일본 분할 보정 실패] 날짜={} 종목={} 오류={}", date, code, QuoteFetchException.reasonOf(failure));
            return false;
        }
    }

    /** 종목 차트에 쓸 일봉(시가·고가·저가·종가·거래량)을 저장한다. 실패해도 종가 보정은 막지 않는다. */
    private void saveCandles(List<OverseasStockDaily> candles, LocalDate date) {
        try {
            dailies.saveAll(candles);
        } catch (RuntimeException failure) {
            log.warn("[일본 종목 일봉 저장 실패] 날짜={} 오류={}", date, failure.getClass().getSimpleName());
        }
    }

    /** 기간 그래프에 쓸 닛케이 지수 일봉을 저장한다. 실패해도 종목 종가 보정은 막지 않는다. */
    private void saveIndexClose(List<DailyBar> indexBars, LocalDate date) {
        try {
            DailyBar bar = indexBars.stream()
                    .filter(candidate -> candidate.date().equals(date))
                    .findFirst()
                    .orElseThrow();
            indexes.save(MarketIndexDaily.create(
                    INDEX_MARKET,
                    date,
                    bar.open().setScale(2, RoundingMode.HALF_UP),
                    bar.high().setScale(2, RoundingMode.HALF_UP),
                    bar.low().setScale(2, RoundingMode.HALF_UP),
                    bar.close().setScale(2, RoundingMode.HALF_UP),
                    bar.volume(),
                    null,
                    KstClock.now()));
        } catch (RuntimeException failure) {
            log.warn("[일본 지수 종가 저장 실패] 날짜={} 오류={}", date, failure.getClass().getSimpleName());
        }
    }

    public record Result(int saved, List<String> failures) {}
}
