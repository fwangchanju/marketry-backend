package kr.co.marketry.domain.stock.collector;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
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
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.ExtendedQuote;
import kr.co.marketry.domain.stock.client.QuoteSource.PricePoint;
import kr.co.marketry.domain.stock.client.QuoteSource.SessionTimes;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.collector.UsaConstituents.Constituent;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuote;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuoteId;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import kr.co.marketry.domain.stock.repository.OverseasIndexQuoteRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.service.OverseasSplitAdjuster;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 미국 장중 시세(프리마켓·정규장·애프터마켓)를 5분마다 저장한다(2026-11-27 사용자 결정, 한국과 같은 구조).
 *
 * <p>화면 종목(S&amp;P 500과 큰 미국 상장 종목)을 20개씩 묶어 야후에서 받는다(종목마다 한 번씩 부르지 않으려는 것이다). 저장 시각은 다른 미국 시세와 같은 뉴욕
 * 현지 시각이고, 한국처럼 "그 시각의 값"이다: 칸 시각 T에는 T 직전까지의 마지막 체결가(끝난 5분 봉의 종가)를 넣는다(2026-12-07 사용자 결정).
 * 예전에는 진행 중인 봉의 값을 봉 시작 시각으로 저장해 칸 값이 적힌 시각보다 약 2분 뒤 값이었고, 마지막 칸이 19:55라 19:59 체결가가 빠졌다.
 * 등락률은 전일 종가 대비(한국의 합산과 같은 뜻)다. 오늘 거래가 아직 없는 종목은 전일 종가 그대로(0%)다.
 *
 * <p>16:00 줄은 종가 수집(UsaQuoteCollector)이 그날 종가로 저장하므로 여기서는 쓰지 않는다. 애프터마켓은 16:05부터 20:00까지 저장한다.
 * 장 마감 뒤에는 애프터마켓 시세가 가장 최근 시세가 되고, 종가는 16:00 줄에 남는다(5거래일 뒤 정리도 16:00 줄만 남긴다).
 * 시가총액은 직전 시세의 시가총액을 가격 변화만큼 늘리거나 줄인다. 받은 종목이 90% 미만이거나 야후가 호출을 제한하면 저장하지 않는다.
 * 장이 열리는 시간은 야후가 그날 알려 주는 프리마켓 시작~애프터마켓 종료 시각을 따라 서머타임·조기 마감일에 따로 손댈 것이 없다.
 */
@Slf4j
@Component
public class UsaIntradayCollector {
    static final String MARKET = "USA";
    static final String INDEX_MARKET = "SP500";
    static final double MIN_SUCCESS_RATIO = 0.9;
    private static final Duration REQUEST_INTERVAL = Duration.ofMillis(200);
    private static final int SNAPSHOT_GRID_MINUTES = 5;
    private static final LocalTime CLOSE_TIME = LocalTime.of(16, 0);
    // 전일 종가 줄을 찾을 때 거슬러 볼 날 수. 주말·연휴를 건너도 마지막 거래일이 들어오게 넉넉히 본다.
    private static final int CLOSE_LOOKBACK_DAYS = 10;
    // 건너뛴 칸을 채우는 최대 개수(1시간). 그보다 길게 비면(서버가 오래 멈춘 경우) 채우지 않는다.
    private static final int MAX_FILL_SLOTS = 12;
    private static final int PRICE_SCALE = 2;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);

    private final QuoteSource client;
    private final OverseasStockQuoteRepository repository;
    private final OverseasIndexQuoteRepository indexQuotes;
    private final UsaConstituents constituents;
    private final OverseasSplitAdjuster splitAdjuster;
    private final Consumer<Duration> sleeper;
    private final Clock clock;

    @Autowired
    public UsaIntradayCollector(
            QuoteSources sources,
            OverseasStockQuoteRepository repository,
            OverseasIndexQuoteRepository indexQuotes,
            UsaConstituents constituents,
            OverseasSplitAdjuster splitAdjuster) {
        this(
                sources,
                repository,
                indexQuotes,
                constituents,
                splitAdjuster,
                UsaIntradayCollector::sleep,
                Clock.systemUTC());
    }

    UsaIntradayCollector(
            QuoteSources sources,
            OverseasStockQuoteRepository repository,
            OverseasIndexQuoteRepository indexQuotes,
            UsaConstituents constituents,
            OverseasSplitAdjuster splitAdjuster,
            Consumer<Duration> sleeper,
            Clock clock) {
        this.client = sources.of(Country.US);
        this.repository = repository;
        this.indexQuotes = indexQuotes;
        this.constituents = constituents;
        this.splitAdjuster = splitAdjuster;
        this.sleeper = sleeper;
        this.clock = clock;
    }

    public Result collect() {
        List<String> symbols =
                constituents.all().stream().map(Constituent::symbol).toList();
        Fetched fetched = fetchAll(symbols);
        if (fetched.quotes().size() < symbols.size() * MIN_SUCCESS_RATIO) {
            String reason = fetched.limited() ? "야후 호출 제한" : "응답 종목 부족";
            return Result.failed(reason + ": " + fetched.quotes().size() + "/" + symbols.size());
        }
        SessionTimes sessions = fetched.quotes().values().iterator().next().sessions();
        LocalDateTime snapshotTime = slotEndAtOrBefore(clock.instant());
        Instant slotEnd = snapshotTime.atZone(UsaMarketSession.NEW_YORK).toInstant();
        // 프리마켓 시작(04:00) 칸부터 애프터마켓 종료(20:00) 칸까지다.
        if (slotEnd.isBefore(sessions.preStart()) || slotEnd.isAfter(sessions.postEnd())) {
            return Result.skipped("미국 장 시간이 아닙니다");
        }
        if (CLOSE_TIME.equals(snapshotTime.toLocalTime())) {
            return Result.skipped("16:00 줄은 종가 수집이 저장합니다");
        }
        // 이 칸을 끝내는 봉(칸 시각 앞 5분)을 야후가 아직 주지 않았으면 저장하지 않는다. 다음 회차가 빈 칸으로 채운다.
        // 프리마켓 시작 칸은 앞에 끝난 봉이 없어 그 시각에 시작한 봉이 왔는지 본다. 오지 않았으면 이 칸은 비우고 04:05 칸부터 저장한다.
        Instant barStart = slotEnd;
        if (slotEnd.isAfter(sessions.preStart())) {
            barStart = slotEnd.minus(Duration.ofMinutes(SNAPSHOT_GRID_MINUTES));
        }
        Instant requiredBarStart = barStart;
        boolean barArrived = fetched.quotes().values().stream()
                .flatMap(quote -> quote.prices().stream())
                .anyMatch(point -> point.time().isBefore(requiredBarStart) == false);
        if (barArrived == false) {
            return Result.skipped("새 시세가 없습니다");
        }
        // 가장 최근 줄이 아니라 이 시각 이전의 가장 최근 줄을 기준으로 삼는다. 조기 마감일(13:00 마감)에는 종가 수집이 16:00 줄을 먼저 저장해서,
        // 최근 줄 기준이면 그 뒤 15:05~15:55 칸이 모두 "16:00보다 앞"이라 저장되지 않고 비었다(2026-11-27).
        LocalDateTime lastSnapshotTime = repository
                .findFirstByIdMarketAndIdSnapshotTimeLessThanEqualOrderByIdSnapshotTimeDesc(MARKET, snapshotTime)
                .map(quote -> quote.getId().getSnapshotTime())
                .orElse(null);
        if (lastSnapshotTime == null) {
            return Result.failed("기준이 될 미국 시세가 없습니다");
        }
        if (snapshotTime.isAfter(lastSnapshotTime) == false) {
            return Result.skipped("새 시세가 없습니다");
        }
        Map<String, OverseasStockQuote> closeByCode = previousCloseRows(snapshotTime.toLocalDate());
        if (adjustSplits(fetched.quotes(), closeByCode, snapshotTime)) {
            closeByCode = previousCloseRows(snapshotTime.toLocalDate());
        }
        Map<String, OverseasStockQuote> lastByCode = new HashMap<>();
        for (OverseasStockQuote quote : repository.findAllByIdMarketAndIdSnapshotTime(MARKET, lastSnapshotTime)) {
            lastByCode.put(quote.getId().getStockCode(), quote);
        }
        // 야후가 새 5분 봉을 늦게 주면 그 회차는 "새 시세가 없습니다"로 넘어가고 다음 회차가 한 칸을 건너뛴다(12/01 12:10·12/02 13:10 뉴욕).
        // 배포로 서버가 재시작할 때도 칸이 빈다. 응답에 5분마다의 가격이 다 들어 있으니 건너뛴 칸도 그 가격으로 함께 저장한다(2026-12-04).
        List<LocalDateTime> skipped = skippedSlots(lastSnapshotTime, snapshotTime);
        List<OverseasStockQuote> rows = new ArrayList<>();
        for (String symbol : symbols) {
            ExtendedQuote quote = fetched.quotes().get(symbol);
            if (quote == null) {
                continue;
            }
            // 직전 칸에 없는 종목(새로 편입)은 그 종목의 가장 최근 줄(보통 종가 수집이 처음 넣은 16:00 줄)을 시가총액 기준으로 삼는다.
            // 예전에는 직전 칸에 없으면 건너뛰어, 새 종목이 5분 칸에 영영 들어오지 못했다(SN·RKT, 2026-12-04).
            OverseasStockQuote last = lastByCode.get(symbol);
            if (last == null) {
                last = repository
                        .findFirstByIdMarketAndIdStockCodeAndIdSnapshotTimeLessThanOrderByIdSnapshotTimeDesc(
                                MARKET, symbol, snapshotTime)
                        .orElse(null);
            }
            // 이 종목의 저장된 시세가 하나도 없으면 시가총액 기준이 없어 넣지 않는다. 종가 수집이 처음 넣는다.
            if (last == null) {
                continue;
            }
            for (LocalDateTime slot : skipped) {
                PricePoint point = slotPrice(quote, slot);
                if (point != null) {
                    rows.add(toQuote(symbol, quote, last, closeByCode.get(symbol), slot, point));
                }
            }
            rows.add(toQuote(
                    symbol, quote, last, closeByCode.get(symbol), snapshotTime, slotPrice(quote, snapshotTime)));
        }
        if (skipped.isEmpty() == false) {
            log.info("[미국장중] 건너뛴 칸 채움: {} | context : {}", skipped, snapshotTime);
        }
        repository.saveAll(rows);
        saveIndexQuote(snapshotTime);
        return Result.saved(snapshotTime, rows.size(), symbols.size());
    }

    /**
     * S&amp;P 500 지수의 그 시각 값을 종목 시세와 같은 시각으로 저장한다(2026-11-27, 일본 닛케이와 같은 방식). 종목처럼 칸 시각 직전까지의 마지막
     * 5분 값을 쓰고, 그 값이 없으면(프리마켓 등 오늘 정규장 거래 전) 지금 값을 쓴다. 지수는 정규장에만 움직여 프리마켓은 전일 종가(0%), 애프터마켓은
     * 그날 종가 무렵 값이 그대로 저장된다. 받지 못해도 종목 시세는 그대로 두고, 그 시각 지수가 없으면 그래프는 종가 기준 막대로 대신한다.
     */
    private void saveIndexQuote(LocalDateTime snapshotTime) {
        try {
            QuoteSource.Quote quote = client.fetchQuote(Instrument.index(Country.US));
            if (quote == null) {
                log.warn("[미국지수] 지수 값을 받지 못했습니다: {}", snapshotTime);
                return;
            }
            BigDecimal value =
                    indexPriceAt(snapshotTime, quote.currentPrice()).setScale(PRICE_SCALE, RoundingMode.HALF_UP);
            BigDecimal previousClose = quote.previousClose().setScale(PRICE_SCALE, RoundingMode.HALF_UP);
            indexQuotes.save(OverseasIndexQuote.create(
                    new OverseasIndexQuoteId(INDEX_MARKET, snapshotTime),
                    value,
                    previousClose,
                    value.subtract(previousClose)
                            .multiply(PERCENT)
                            .divide(previousClose, PRICE_SCALE, RoundingMode.HALF_UP)));
        } catch (RuntimeException failure) {
            log.warn("[미국지수] 지수 저장 실패: {} {}", snapshotTime, failure.getMessage());
        }
    }

    /** 지수의 칸 시각 직전 5분 값. 받지 못했거나 그 시각 앞의 오늘 값이 없으면 지금 값을 쓴다. */
    private BigDecimal indexPriceAt(LocalDateTime snapshotTime, BigDecimal currentPrice) {
        try {
            for (ExtendedQuote quote : client.fetchIntradayQuotes(List.of(Instrument.index(Country.US)))) {
                PricePoint point = slotPrice(quote, snapshotTime);
                if (point != null) {
                    return point.price();
                }
            }
        } catch (RuntimeException failure) {
            log.warn("[미국지수] 5분 값을 받지 못해 지금 값을 씁니다: {} {}", snapshotTime, failure.getMessage());
        }
        return currentPrice;
    }

    // 20개씩 묶어 받는다. 야후가 호출을 제한하면(429) 나머지 묶음은 부르지 않는다.
    private Fetched fetchAll(List<String> symbols) {
        Map<String, ExtendedQuote> quotes = new HashMap<>();
        for (int start = 0; start < symbols.size(); start += client.maxBatchSize()) {
            List<String> batch = symbols.subList(start, Math.min(symbols.size(), start + client.maxBatchSize()));
            try {
                for (ExtendedQuote quote : client.fetchIntradayQuotes(batch.stream()
                        .map(symbol -> Instrument.stock(Country.US, symbol))
                        .toList())) {
                    quotes.put(quote.symbol(), quote);
                }
            } catch (QuoteFetchException failure) {
                log.warn("[미국장중] 묶음 조회 실패: status={} | context : {}", failure.status(), batch.getFirst());
                if (failure.rateLimited()) {
                    return new Fetched(quotes, true);
                }
            } catch (RuntimeException failure) {
                log.warn("[미국장중] 묶음 조회 실패: {} | context : {}", failure.getMessage(), batch.getFirst());
            }
            sleeper.accept(REQUEST_INTERVAL);
        }
        return new Fetched(quotes, false);
    }

    /**
     * 직전에 저장한 칸과 이번 칸 사이에 빈 5분 칸들. 같은 날이고 1시간 이내일 때만 돌려준다(다른 날이면 밤사이라 빈 칸이 아니다).
     * 16:00 칸은 종가 수집이 저장하므로 넣지 않는다.
     */
    static List<LocalDateTime> skippedSlots(LocalDateTime lastSnapshotTime, LocalDateTime snapshotTime) {
        List<LocalDateTime> slots = new ArrayList<>();
        if (lastSnapshotTime.toLocalDate().equals(snapshotTime.toLocalDate()) == false) {
            return slots;
        }
        for (LocalDateTime slot = lastSnapshotTime.plusMinutes(SNAPSHOT_GRID_MINUTES);
                slot.isBefore(snapshotTime);
                slot = slot.plusMinutes(SNAPSHOT_GRID_MINUTES)) {
            if (CLOSE_TIME.equals(slot.toLocalTime()) == false) {
                slots.add(slot);
            }
        }
        return slots.size() > MAX_FILL_SLOTS ? List.of() : slots;
    }

    /**
     * 그 칸에 넣을 가격. 정규장 시작 칸(09:30)은 정규장 첫 5분 봉의 받은 시점 값(약 09:32 가격)을 쓴다. 한국 09:00 칸처럼 09:30을 정규장 첫 칸으로
     * 보이게 하려는 것이다(2026-12-08 사용자 결정). 묶음 응답에 시가가 없어 개장 시가 대신 개장 직후 값을 쓰고, 그 봉이 아직 없으면 직전 값을 쓴다.
     * 프리마켓 시작 칸(04:00)도 첫 5분 봉의 받은 시점 값(약 04:02 가격)을 쓴다. 첫 시세를 5분 일찍 보이려는 것이다(2026-12-28 사용자 결정).
     * 그때까지 거래가 없는 종목은 null이라 전일 종가(0%)로 저장된다.
     */
    static PricePoint slotPrice(ExtendedQuote quote, LocalDateTime slot) {
        Instant slotStart = slot.atZone(UsaMarketSession.NEW_YORK).toInstant();
        if (slotStart.equals(quote.sessions().preStart())) {
            return priceAt(quote, slot.plusMinutes(SNAPSHOT_GRID_MINUTES));
        }
        Instant regularStart = quote.sessions().regularStart();
        if (slotStart.equals(regularStart)) {
            for (PricePoint point : quote.prices()) {
                if (point.time().equals(regularStart)) {
                    return point;
                }
            }
        }
        return priceAt(quote, slot);
    }

    /**
     * 그 칸 시각(뉴욕 시각) 직전까지 오늘 장 시간에 거래된 마지막 가격. 야후의 5분 가격은 봉 시작 시각에 붙어 있어 칸 시각보다 앞선 봉만 쓴다(칸 시각에
     * 시작한 봉은 그 뒤의 값이다). 없으면 null이다.
     */
    static PricePoint priceAt(ExtendedQuote quote, LocalDateTime slot) {
        Instant slotEnd = slot.atZone(UsaMarketSession.NEW_YORK).toInstant();
        PricePoint found = null;
        for (PricePoint point : quote.prices()) {
            boolean inSession = point.time().isBefore(quote.sessions().preStart()) == false
                    && point.time().isAfter(quote.sessions().postEnd()) == false;
            if (inSession && point.time().isBefore(slotEnd)) {
                found = point;
            }
        }
        return found;
    }

    /** 전일 종가와 크게 벌어진 종목만 일봉을 받아 분할인지 확인하고, 분할이면 앞의 저장값을 고친다. 고친 종목이 있으면 true다. */
    private boolean adjustSplits(
            Map<String, ExtendedQuote> fetched,
            Map<String, OverseasStockQuote> closeByCode,
            LocalDateTime snapshotTime) {
        LocalDate day = snapshotTime.toLocalDate();
        boolean adjusted = false;
        for (Map.Entry<String, ExtendedQuote> entry : fetched.entrySet()) {
            String symbol = entry.getKey();
            OverseasStockQuote close = closeByCode.get(symbol);
            PricePoint point = slotPrice(entry.getValue(), snapshotTime);
            if (close != null
                    && point != null
                    && OverseasSplitAdjuster.isJump(close.getCurrentPrice(), point.price())) {
                try {
                    List<QuoteSource.DailyBar> bars = client.fetchDailyBars(
                            Instrument.stock(Country.US, symbol),
                            day.minusDays(OverseasSplitAdjuster.LOOKBACK_DAYS),
                            day);
                    adjusted |= splitAdjuster.adjustPast(MARKET, symbol, day, bars);
                } catch (RuntimeException failure) {
                    log.warn("[미국장중] 분할 확인 실패: {} | context : {}", QuoteFetchException.reasonOf(failure), symbol);
                }
                sleeper.accept(REQUEST_INTERVAL);
            }
        }
        return adjusted;
    }

    /**
     * 이 날짜 앞의 가장 최근 16:00 종가 줄. 등락률의 기준(전일 종가)으로 쓴다. 프리마켓 동안 야후의 전일 종가는 하루 전 값(그저께 종가)으로
     * 와서 등락률이 틀렸다(2026-12-03 NVDA 프리마켓 -6.34%, 실제 어제 종가 대비 약 -3.4%). 저장된 종가는 저녁 종가 확인이 야후 확정 종가로
     * 맞춰 둔다. 애프터마켓도 그날 16:00이 아니라 그 앞 종가를 기준으로 삼아 지금처럼 합산 등락률이 된다.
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

    // 저장된 전일 종가가 있으면 그 값을, 없으면(새로 편입·그날 종가가 빠진 종목) 야후의 전일 종가를 쓴다.
    private static OverseasStockQuote toQuote(
            String symbol,
            ExtendedQuote quote,
            OverseasStockQuote last,
            OverseasStockQuote close,
            LocalDateTime snapshotTime,
            PricePoint point) {
        BigDecimal previousClose = close == null ? quote.previousClose() : close.getCurrentPrice();
        previousClose = previousClose.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
        BigDecimal price = previousClose;
        if (point != null) {
            price = point.price().setScale(PRICE_SCALE, RoundingMode.HALF_UP);
        }
        return OverseasStockQuote.create(
                new OverseasStockQuoteId(MARKET, symbol, snapshotTime),
                price,
                previousClose,
                price.subtract(previousClose)
                        .multiply(PERCENT)
                        .divide(previousClose, PRICE_SCALE, RoundingMode.HALF_UP),
                last.getTotalMarketValue().multiply(price).divide(last.getCurrentPrice(), 0, RoundingMode.HALF_UP));
    }

    // 지금을 뉴욕 현지 시각으로 바꿔 5분 단위로 내린 칸 시각. 이 칸의 값은 그 직전에 끝난 5분 봉이다. 16:00 종가와 같은 현지 시각 기준이다.
    static LocalDateTime slotEndAtOrBefore(Instant now) {
        LocalDateTime time = LocalDateTime.ofInstant(now, UsaMarketSession.NEW_YORK);
        return time.withSecond(0)
                .withNano(0)
                .withMinute(time.getMinute() / SNAPSHOT_GRID_MINUTES * SNAPSHOT_GRID_MINUTES);
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("미국 장중 수집이 중단됐습니다", interrupted);
        }
    }

    private record Fetched(Map<String, ExtendedQuote> quotes, boolean limited) {}

    /** 한 회차 결과. 저장하지 않았으면 reason에 이유가 있고, fetchFailed는 야후 응답 부족·호출 제한처럼 실패로 세는 경우다(장 시간 밖·새 시세 없음은 정상이라 아니다). */
    public record Result(
            boolean saved,
            LocalDateTime snapshotTime,
            int savedCount,
            int totalCount,
            String reason,
            boolean fetchFailed) {
        static Result saved(LocalDateTime snapshotTime, int savedCount, int totalCount) {
            return new Result(true, snapshotTime, savedCount, totalCount, null, false);
        }

        static Result skipped(String reason) {
            return new Result(false, null, 0, 0, reason, false);
        }

        static Result failed(String reason) {
            return new Result(false, null, 0, 0, reason, true);
        }
    }
}
