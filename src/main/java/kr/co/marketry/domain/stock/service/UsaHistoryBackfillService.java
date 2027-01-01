package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.client.QuoteSource.IndexSession;
import kr.co.marketry.domain.stock.client.QuoteSource.MarketValue;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.collector.UsaConstituents;
import kr.co.marketry.domain.stock.collector.UsaConstituents.Constituent;
import kr.co.marketry.domain.stock.collector.UsaMarketSession;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.repository.HistoryBackfillProgressRepository;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.util.OverseasQuoteMath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 미국 종목의 과거 종가를 야후에서 받는다. 관리자가 시작할 때만 돈다.
 *
 * <p>과거 시가총액은 날짜별로 없어, 야후의 최신 시가총액을 주가 비율로 환산한다. 종가가 아직 확정되지 않은 날짜는 받지 않는다. 마지막
 * 종가를 저장하는 일은 수집기가 맡는다.
 */
@Service
public class UsaHistoryBackfillService {
    static final String MARKET = "USA";
    static final String INDEX_MARKET = "SP500";
    private static final String JOB = "USA";
    private static final LocalTime CLOSE_TIME = LocalTime.of(16, 0);
    private static final Duration CALL_INTERVAL = Duration.ofSeconds(1);
    private static final Duration CLOSE_GRACE = Duration.ofMinutes(30);
    private static final int LOOKBACK_DAYS = 14;

    private final QuoteSource client;
    private final OverseasStockQuoteRepository quotes;
    private final MarketIndexDailyRepository indexes;
    private final OverseasStockDailyRepository dailies;
    private final UsaConstituents constituents;
    private final Clock clock;
    private final OverseasBackfillRun backfill;

    @Autowired
    public UsaHistoryBackfillService(
            QuoteSources sources,
            OverseasStockQuoteRepository quotes,
            MarketIndexDailyRepository indexes,
            OverseasStockDailyRepository dailies,
            HistoryBackfillProgressRepository progress,
            UsaConstituents constituents) {
        this(sources, quotes, indexes, dailies, progress, constituents, Clock.system(ZoneId.of("Asia/Seoul")));
    }

    UsaHistoryBackfillService(
            QuoteSources sources,
            OverseasStockQuoteRepository quotes,
            MarketIndexDailyRepository indexes,
            OverseasStockDailyRepository dailies,
            HistoryBackfillProgressRepository progress,
            UsaConstituents constituents,
            Clock clock) {
        this.client = sources.of(Country.US);
        this.quotes = quotes;
        this.indexes = indexes;
        this.dailies = dailies;
        this.constituents = constituents;
        this.clock = clock;
        this.backfill = new OverseasBackfillRun(JOB, "미국", progress, clock);
    }

    public OverseasBackfillStatus status() {
        return backfill.status();
    }

    public OverseasBackfillStatus start(LocalDate from, LocalDate to) {
        return start(from, to, allItems());
    }

    /**
     * 한 종목만 받는다. 지수에 새로 들어온 종목(2026-12-02 SN)의 과거 자료를 채울 때 쓴다. 전체를 다시 받으면 이미 확인된 다른 종목의
     * 종가 줄까지 덮어쓰므로 그 종목만 받는다.
     */
    public OverseasBackfillStatus startSymbol(LocalDate from, LocalDate to, String symbol) {
        boolean listed = constituents.all().stream()
                .anyMatch(constituent -> constituent.symbol().equals(symbol));
        if (listed == false) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, "미국 종목 목록에 없는 종목입니다");
        }
        return start(from, to, List.of(symbol));
    }

    /** 목록에 새로 넣어 저장된 시세가 하나도 없는 종목만 받는다. */
    public OverseasBackfillStatus startNew(LocalDate from, LocalDate to) {
        return start(from, to, newItems());
    }

    List<String> newItems() {
        return constituents.all().stream()
                .map(Constituent::symbol)
                .filter(symbol -> quotes.existsByIdMarketAndIdStockCode(MARKET, symbol) == false)
                .toList();
    }

    private OverseasBackfillStatus start(LocalDate from, LocalDate to, List<String> items) {
        if (from.isAfter(to)) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, "시작일이 종료일보다 늦습니다");
        }
        LocalDate effectiveTo = completedDayAtOrBefore(to);
        if (from.isAfter(effectiveTo)) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, "받을 수 있는 종가가 시작일보다 앞입니다");
        }
        return backfill.start(from, effectiveTo, "usa-history-backfill", () -> run(from, effectiveTo, items));
    }

    /** 종가가 확정된 가장 최근 날짜 이하로 종료일을 줄인다. 장이 끝나기 전의 오늘 봉은 값이 아직 움직여서 받지 않는다. */
    LocalDate completedDayAtOrBefore(LocalDate to) {
        IndexSession session = client.fetchIndexSession(Instrument.index(Country.US));
        LocalDate latest = session.latestBarDate();
        Instant closeAt = UsaMarketSession.closeTimeOf(session);
        if (closeAt == null || Instant.now(clock).isBefore(closeAt.plus(CLOSE_GRACE))) {
            latest = latest.minusDays(1);
        }
        return to.isAfter(latest) ? latest : to;
    }

    void run(LocalDate from, LocalDate to) {
        run(from, to, allItems());
    }

    private List<String> allItems() {
        List<String> items = new ArrayList<>();
        items.add(INDEX_MARKET);
        for (Constituent constituent : constituents.all()) {
            items.add(constituent.symbol());
        }
        return items;
    }

    void run(LocalDate from, LocalDate to, List<String> items) {
        backfill.run(
                from,
                to,
                items,
                item -> INDEX_MARKET.equals(item) ? backfillIndex(from, to) : backfillStock(item, from, to));
    }

    private int backfillIndex(LocalDate from, LocalDate to) throws InterruptedException {
        List<DailyBar> bars = client.fetchDailyBars(Instrument.index(Country.US), from, to);
        pause(CALL_INTERVAL);
        indexes.saveAll(OverseasBackfillRows.toIndexDailies(INDEX_MARKET, bars, LocalDateTime.now(clock)));
        return bars.size();
    }

    private int backfillStock(String symbol, LocalDate from, LocalDate to) throws InterruptedException {
        List<DailyBar> bars =
                client.fetchDailyBars(Instrument.stock(Country.US, symbol), from.minusDays(LOOKBACK_DAYS), to);
        pause(CALL_INTERVAL);
        // 야후 시가총액 기록은 종목마다 마지막 갱신일이 다르다(2025-10-02에 멈춘 종목이 많다). 일봉과 같은 시작일부터 찾아서 가장 최근
        // 기록을 놓치지 않고, 그 기록의 날짜가 받은 일봉 안에 들어와 그날 종가로 환산할 수 있게 한다.
        MarketValue marketValue = marketValueOf(symbol, from, to);
        pause(CALL_INTERVAL);
        BigDecimal baseClose = OverseasQuoteMath.closeOn(bars, marketValue.date());
        List<OverseasStockQuote> rows =
                OverseasBackfillRows.toQuotes(MARKET, CLOSE_TIME, symbol, bars, marketValue.value(), baseClose, from);
        quotes.saveAll(rows);
        dailies.saveAll(OverseasBackfillRows.toDailies(MARKET, symbol, bars, from, LocalDateTime.now(clock)));
        OverseasBackfillRows.saveAtLatestSnapshot(quotes, rows);
        return rows.size();
    }

    /**
     * 야후의 최신 시가총액. 최근에 분리 상장한 종목은 야후에 기록이 없어 과거를 전혀 받지 못했다(2026-12-16 SNDK). 그때는 우리가 저장한 가장
     * 최근 종가 줄의 시가총액을 쓴다. 통신 실패는 그대로 실패로 둔다.
     */
    private MarketValue marketValueOf(String symbol, LocalDate from, LocalDate to) {
        try {
            return client.fetchMarketValue(instrumentOf(symbol), from.minusDays(LOOKBACK_DAYS), to);
        } catch (IllegalStateException missing) {
            return quotes.findFirstByIdMarketAndIdStockCodeAndIdSnapshotTimeLessThanOrderByIdSnapshotTimeDesc(
                            MARKET, symbol, to.atTime(CLOSE_TIME).plusMinutes(1))
                    .map(quote ->
                            new MarketValue(quote.getId().getSnapshotTime().toLocalDate(), quote.getTotalMarketValue()))
                    .orElseThrow(() -> missing);
        }
    }

    /** 예탁증서 비율은 종목 목록에만 있다. */
    private Instrument instrumentOf(String symbol) {
        return constituents.all().stream()
                .filter(constituent -> constituent.symbol().equals(symbol))
                .findFirst()
                .map(Constituent::instrument)
                .orElseThrow();
    }

    void pause(Duration duration) throws InterruptedException {
        Thread.sleep(duration);
    }
}
