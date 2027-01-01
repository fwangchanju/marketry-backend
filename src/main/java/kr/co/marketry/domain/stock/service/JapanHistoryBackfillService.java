package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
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
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.client.QuoteSource.MarketValue;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.collector.JapanMarketReference;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.repository.HistoryBackfillProgressRepository;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.util.OverseasQuoteMath;
import org.springframework.stereotype.Service;

/**
 * 일본 종목과 닛케이 지수의 과거 값을 야후에서 받는다. 관리자가 시작할 때만 돈다.
 *
 * <p>과거 시가총액은 날짜별로 없어, 야후의 최신 시가총액을 주가 비율로 환산한다. 그 날짜 15:30 행은 야후 값으로 덮어쓰고, 이후 5분
 * 시세의 시가총액도 같은 기준으로 맞춰 다음 수집이 옛 기준을 이어 가지 않게 한다.
 */
@Service
public class JapanHistoryBackfillService {
    static final String MARKET = "JAPAN";
    static final String INDEX_MARKET = "NIKKEI225";
    private static final String JOB = "JAPAN";
    private static final LocalTime CLOSE_TIME = LocalTime.of(15, 30);
    private static final Duration CALL_INTERVAL = Duration.ofSeconds(1);
    private static final int LOOKBACK_DAYS = 14;
    private static final int MARKET_VALUE_LOOKBACK_DAYS = 400;

    private final QuoteSources sources;
    private final OverseasStockQuoteRepository quotes;
    private final OverseasStockDailyRepository dailies;
    private final MarketIndexDailyRepository indexes;
    private final Clock clock = Clock.system(ZoneId.of("Asia/Seoul"));
    private final OverseasBackfillRun backfill;

    public JapanHistoryBackfillService(
            QuoteSources sources,
            OverseasStockQuoteRepository quotes,
            OverseasStockDailyRepository dailies,
            MarketIndexDailyRepository indexes,
            HistoryBackfillProgressRepository progress) {
        this.sources = sources;
        this.quotes = quotes;
        this.dailies = dailies;
        this.indexes = indexes;
        this.backfill = new OverseasBackfillRun(JOB, "일본", progress, clock);
    }

    public OverseasBackfillStatus status() {
        return backfill.status();
    }

    public OverseasBackfillStatus start(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, "시작일이 종료일보다 늦습니다");
        }
        return backfill.start(from, to, "japan-history-backfill", () -> run(from, to));
    }

    /**
     * 목록에 새로 넣어 저장된 시세가 하나도 없는 종목만 받는다. 5분 수집은 직전 칸에 있는 종목만 이어 받으므로, 장이 닫힌
     * 동안 끝내야 다음 장부터 새 종목이 빠짐없이 들어온다.
     */
    public OverseasBackfillStatus startNew(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, "시작일이 종료일보다 늦습니다");
        }
        List<String> items = newItems();
        return backfill.start(from, to, "japan-history-backfill", () -> run(from, to, items));
    }

    List<String> newItems() {
        return JapanMarketReference.constituentCodes().stream()
                .filter(code -> quotes.existsByIdMarketAndIdStockCode(MARKET, code) == false)
                .sorted()
                .toList();
    }

    void run(LocalDate from, LocalDate to) {
        List<String> items = new ArrayList<>();
        items.add(INDEX_MARKET);
        quotes.findFirstByIdMarketOrderByIdSnapshotTimeDesc(MARKET)
                .ifPresent(latest -> quotes.findAllByIdMarketAndIdSnapshotTime(
                                MARKET, latest.getId().getSnapshotTime())
                        .forEach(quote -> items.add(quote.getId().getStockCode())));
        run(from, to, items);
    }

    void run(LocalDate from, LocalDate to, List<String> items) {
        backfill.run(
                from,
                to,
                items,
                item -> INDEX_MARKET.equals(item) ? backfillIndex(from, to) : backfillStock(item, from, to));
    }

    private int backfillIndex(LocalDate from, LocalDate to) throws InterruptedException {
        List<DailyBar> bars = sources.of(Country.JP).fetchDailyBars(Instrument.index(Country.JP), from, to);
        pause(CALL_INTERVAL);
        indexes.saveAll(OverseasBackfillRows.toIndexDailies(INDEX_MARKET, bars, LocalDateTime.now(clock)));
        return bars.size();
    }

    private int backfillStock(String stockCode, LocalDate from, LocalDate to) throws InterruptedException {
        List<DailyBar> bars = sources.of(Country.JP)
                .fetchDailyBars(Instrument.stock(Country.JP, stockCode), from.minusDays(LOOKBACK_DAYS), to);
        pause(CALL_INTERVAL);
        MarketValue marketValue = sources.of(Country.JP)
                .fetchMarketValue(
                        Instrument.stock(Country.JP, stockCode), to.minusDays(MARKET_VALUE_LOOKBACK_DAYS), to);
        pause(CALL_INTERVAL);
        BigDecimal baseClose = OverseasQuoteMath.closeOn(bars, marketValue.date());
        List<OverseasStockQuote> rows = OverseasBackfillRows.toQuotes(
                MARKET, CLOSE_TIME, stockCode, bars, marketValue.value(), baseClose, from);
        quotes.saveAll(rows);
        dailies.saveAll(OverseasBackfillRows.toDailies(MARKET, stockCode, bars, from, LocalDateTime.now(clock)));
        // 이미 쌓인 이후 5분 시세의 시가총액도 같은 기준으로 맞춘다.
        List<OverseasStockQuote> later =
                quotes.findAllByIdMarketAndIdStockCodeAndIdSnapshotTimeAfter(MARKET, stockCode, to.atTime(CLOSE_TIME));
        later.forEach(quote -> quote.changeMarketValue(
                OverseasQuoteMath.marketValueOf(marketValue.value(), baseClose, quote.getCurrentPrice())));
        quotes.saveAll(later);
        OverseasBackfillRows.saveAtLatestSnapshot(quotes, rows);
        return rows.size();
    }

    void pause(Duration duration) throws InterruptedException {
        Thread.sleep(duration);
    }
}
