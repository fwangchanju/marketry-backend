package kr.co.marketry.domain.stock.collector;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.ExtendedQuote;
import kr.co.marketry.domain.stock.client.QuoteSource.PricePoint;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.PriceEvent;
import kr.co.marketry.domain.stock.dto.DayFlow;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.service.TaiwanQuoteWriter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 화면에 보이는 대만 종목(시가총액 상위 500개)의 장중 5분 시세를 받아 저장한다. 종가는 {@link TaiwanQuoteCollector}가 거래소에서 받아 13:30 줄을
 * 덮어쓰며, 그 뒤에는 이 수집기가 그날 값을 건드리지 않는다.
 *
 * <p>응답에 그날 5분 가격이 모두 들어 있어, 재시작 등으로 빠진 칸은 다음 회차에 함께 채운다. 시세는 약 20분 늦게 온다.
 */
@Slf4j
@Component
public class TaiwanIntradayCollector {
    private static final String MARKET = TaiwanQuoteWriter.MARKET;
    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final LocalTime OPEN_TIME = LocalTime.of(9, 0);
    private static final LocalTime CLOSE_TIME = LocalTime.of(13, 30);
    private static final int SLOT_MINUTES = 5;
    private static final int MIN_SUCCESS_PERCENT = 90;
    private static final int PRICE_SCALE = 2;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);
    private static final Duration REQUEST_INTERVAL = Duration.ofMillis(200);

    private final QuoteSources sources;
    private final TaiwanStocks stocks;
    private final TaiwanPreviousClose previousClose;
    private final TaiwanExchangeClient exchange;
    private final TaiwanQuoteWriter writer;
    private final OverseasStockQuoteRepository quotes;
    private final Consumer<Duration> sleeper;

    private LocalDate eventsDay;
    private Map<String, PriceEvent> events = Map.of();

    @Autowired
    public TaiwanIntradayCollector(
            QuoteSources sources,
            TaiwanStocks stocks,
            TaiwanPreviousClose previousClose,
            TaiwanExchangeClient exchange,
            TaiwanQuoteWriter writer,
            OverseasStockQuoteRepository quotes) {
        this(sources, stocks, previousClose, exchange, writer, quotes, TaiwanIntradayCollector::sleep);
    }

    TaiwanIntradayCollector(
            QuoteSources sources,
            TaiwanStocks stocks,
            TaiwanPreviousClose previousClose,
            TaiwanExchangeClient exchange,
            TaiwanQuoteWriter writer,
            OverseasStockQuoteRepository quotes,
            Consumer<Duration> sleeper) {
        this.sources = sources;
        this.stocks = stocks;
        this.previousClose = previousClose;
        this.exchange = exchange;
        this.writer = writer;
        this.quotes = quotes;
        this.sleeper = sleeper;
    }

    /** 한 번에 한 회차만 부른다(예약 작업이 순서를 지킨다). */
    public Result collect(Instant now) {
        LocalDate day = now.atZone(TAIPEI).toLocalDate();
        if (writer.lastSavedDay().filter(saved -> saved.isBefore(day) == false).isPresent()) {
            return Result.skipped("오늘 종가를 이미 저장했습니다");
        }
        LocalDate previousDay = previousClose.of(day).getId().getTradeDate();
        Map<String, OverseasStockQuote> previous = rowsAt(previousDay.atTime(CLOSE_TIME));
        List<TaiwanStocks.Stock> targets = stocks.top().stream()
                .filter(stock -> previous.containsKey(stock.code()))
                .toList();
        if (targets.isEmpty()) {
            throw new IllegalStateException("대만 종목의 전 거래일 종가가 없습니다: " + previousDay);
        }

        Map<String, List<PricePoint>> fetched = fetchAll(targets, day);
        if (fetched.size() * 100 < targets.size() * MIN_SUCCESS_PERCENT) {
            throw new IllegalStateException("받은 대만 종목이 너무 적습니다: " + fetched.size() + "/" + targets.size());
        }
        Instant dataTime = fetched.values().stream()
                .flatMap(List::stream)
                .map(PricePoint::time)
                .max(Instant::compareTo)
                .orElse(null);
        if (dataTime == null) {
            return Result.skipped("오늘 시세가 없습니다(개장 전이거나 휴장)");
        }
        // 시세가 늦게 오므로 지금 시각이 아니라 받은 값의 시각으로 끝난 칸을 가린다. 진행 중인 칸을 끝난 값으로 저장하지 않기 위해서다.
        boolean closed = LocalDateTime.ofInstant(dataTime, TAIPEI).toLocalTime().isBefore(CLOSE_TIME) == false;
        List<LocalDateTime> slots = slotsUntil(day, dataTime);
        if (slots.isEmpty()) {
            return Result.skipped("끝난 5분 칸이 아직 없습니다");
        }

        NavigableSet<LocalDateTime> savedSlots = savedSlots(day);
        Map<String, OverseasStockQuote> lastRows = savedSlots.isEmpty() ? Map.of() : rowsAt(savedSlots.last());
        Map<String, PriceEvent> todayEvents = eventsOf(previousDay, day);
        // 묶음마다 받는 시각이 조금씩 달라 마지막 칸에 덜 들어온 종목이 있을 수 있다. 가장 최근 칸은 다음 회차에 한 번 더 덮어쓴다.
        List<LocalDateTime> slotsToSave = slots.stream()
                .filter(slot -> savedSlots.contains(slot) == false
                        || slot.equals(savedSlots.last())
                        || slot.equals(slots.getLast()))
                .toList();
        List<OverseasStockQuote> rows = new ArrayList<>();
        for (TaiwanStocks.Stock stock : targets) {
            OverseasStockQuote close = previous.get(stock.code());
            PriceEvent event = todayEvents.get(stock.code());
            List<PricePoint> points = fetched.get(stock.code());
            TreeMap<LocalDateTime, BigDecimal> values = points == null
                    ? new TreeMap<>()
                    : new TreeMap<>(TaiwanIndexCollector.valuesOf(points, day, closed ? now : dataTime));
            OverseasStockQuote lastRow = lastRows.get(stock.code());
            // 오늘 한 번도 받지 못한 종목은 값을 모르므로 저장하지 않는다. 0%로 넣으면 거래가 없는 종목과 구분되지 않는다.
            if (points == null && lastRow == null) {
                continue;
            }
            // 기준가를 모르면 등락률을, 비율을 모르면 시가총액을 구할 수 없다. 그 종목만 빼고 나머지는 저장한다.
            if (event != null && (event.hasBase() == false || event.hasFactor() == false)) {
                continue;
            }
            for (LocalDateTime slot : slotsToSave) {
                Map.Entry<LocalDateTime, BigDecimal> value = values.floorEntry(slot);
                BigDecimal price = value != null ? value.getValue() : null;
                // 이번에 못 받은 종목은 저장해 둔 마지막 값을 잇는다.
                if (points == null) {
                    price = lastRow.getCurrentPrice();
                }
                rows.add(toQuote(close, event, price, slot));
            }
        }
        quotes.saveAll(rows);
        return new Result(slots.getLast(), slotsToSave.size(), fetched.size(), targets.size(), null);
    }

    /** 오늘 값만 남긴 5분 가격. 받았지만 오늘 거래가 없는 종목은 빈 목록이고, 받지 못한 종목은 들어 있지 않다. */
    private Map<String, List<PricePoint>> fetchAll(List<TaiwanStocks.Stock> targets, LocalDate day) {
        QuoteSource source = sources.forTaiwanIntraday();
        Map<String, List<PricePoint>> fetched = new HashMap<>();
        for (int start = 0; start < targets.size(); start += source.maxBatchSize()) {
            List<Instrument> batch =
                    targets.subList(start, Math.min(targets.size(), start + source.maxBatchSize())).stream()
                            .map(TaiwanIntradayCollector::instrumentOf)
                            .toList();
            try {
                for (ExtendedQuote quote : source.fetchIntradayQuotes(batch)) {
                    fetched.put(
                            quote.symbol(),
                            quote.prices().stream()
                                    .filter(point -> LocalDate.ofInstant(point.time(), TAIPEI)
                                            .equals(day))
                                    .toList());
                }
            } catch (RuntimeException failure) {
                log.warn(
                        "[대만장중] 묶음 조회 실패: {} | context : {}",
                        QuoteFetchException.reasonOf(failure),
                        batch.getFirst().code());
                // 야후가 호출을 제한하면(429) 나머지 묶음은 부르지 않는다. 같은 야후를 쓰는 일본 수집까지 막히지 않게 한다.
                if (failure instanceof QuoteFetchException fetch && fetch.rateLimited()) {
                    break;
                }
            }
            sleeper.accept(REQUEST_INTERVAL);
        }
        return fetched;
    }

    private static Instrument instrumentOf(TaiwanStocks.Stock stock) {
        return stock.listing() == TaiwanStocks.Listing.TPEX
                ? Instrument.otcStock(Country.TW, stock.code())
                : Instrument.stock(Country.TW, stock.code());
    }

    /** 09:05부터 받은 값의 시각까지 끝난 5분 칸. 마지막은 13:30이다. */
    static List<LocalDateTime> slotsUntil(LocalDate day, Instant dataTime) {
        LocalDateTime until = LocalDateTime.ofInstant(dataTime, TAIPEI);
        LocalDateTime close = day.atTime(CLOSE_TIME);
        List<LocalDateTime> slots = new ArrayList<>();
        for (LocalDateTime slot = day.atTime(OPEN_TIME).plusMinutes(SLOT_MINUTES);
                slot.isAfter(until) == false && slot.isAfter(close) == false;
                slot = slot.plusMinutes(SLOT_MINUTES)) {
            slots.add(slot);
        }
        return slots;
    }

    // 받지 못한 종목은 줄이 없으므로 한 종목이 아니라 그날 저장한 모든 줄로 칸을 찾는다.
    private NavigableSet<LocalDateTime> savedSlots(LocalDate day) {
        return quotes.findFlowPoints(MARKET, day.atStartOfDay(), day.atTime(CLOSE_TIME)).stream()
                .map(DayFlow.Point::snapshotTime)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private Map<String, OverseasStockQuote> rowsAt(LocalDateTime time) {
        Map<String, OverseasStockQuote> rows = new HashMap<>();
        quotes.findAllByIdMarketAndIdSnapshotTime(MARKET, time)
                .forEach(quote -> rows.put(quote.getId().getStockCode(), quote));
        return rows;
    }

    /**
     * 오늘 기준가가 바뀐 종목(배당락·분할·감자). 거래소가 그날 아침에 올려 두며 하루에 한 번만 받는다. 받지 못하면 전 거래일 종가를 기준으로 저장하고 다음
     * 회차에 다시 받는다. 그동안 저장한 등락률은 종가를 저장할 때 바로잡는다.
     */
    private Map<String, PriceEvent> eventsOf(LocalDate previousDay, LocalDate day) {
        if (day.equals(eventsDay)) {
            return events;
        }
        try {
            Map<String, PriceEvent> found = new HashMap<>();
            exchange.fetchPriceEvents(previousDay.plusDays(1), day).forEach(event -> {
                if (event.hasBase() == false || event.hasFactor() == false) {
                    log.warn("[대만장중] 기준가나 배당 숫자가 없어 오늘 지도에서 뺍니다 | context : {}", event.stockCode());
                }
                found.put(event.stockCode(), event);
            });
            events = Map.copyOf(found);
            eventsDay = day;
            return events;
        } catch (RuntimeException failure) {
            log.warn("[대만장중] 배당락 자료를 받지 못해 전 거래일 종가를 기준으로 씁니다: {}", failure.getMessage());
            return Map.of();
        }
    }

    /** price가 null이면 시세는 받았지만 아직 거래가 없는 종목이라 기준가 그대로 0%로 둔다. */
    private static OverseasStockQuote toQuote(
            OverseasStockQuote close, PriceEvent event, BigDecimal price, LocalDateTime slot) {
        BigDecimal base = scaled(event == null ? close.getCurrentPrice() : event.base());
        BigDecimal current = price == null ? base : scaled(price);
        // 시가총액은 직전 종가에서 주가 변화만큼 잇는다. 분할·감자는 직전 종가를 새 기준으로 바꿔 비교한다.
        BigDecimal comparable = event == null
                ? close.getCurrentPrice()
                : close.getCurrentPrice().multiply(event.factor());
        return OverseasStockQuote.create(
                new OverseasStockQuoteId(MARKET, close.getId().getStockCode(), slot),
                current,
                base,
                current.subtract(base).multiply(PERCENT).divide(base, PRICE_SCALE, RoundingMode.HALF_UP),
                close.getTotalMarketValue()
                        .multiply(current)
                        .divide(comparable, MathContext.DECIMAL64)
                        .setScale(0, RoundingMode.HALF_UP));
    }

    private static BigDecimal scaled(BigDecimal value) {
        return value.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("대만 장중 시세 수집이 중단됐습니다", interrupted);
        }
    }

    /** reason은 저장하지 않은 이유이고, 저장했으면 null이다. */
    public record Result(LocalDateTime snapshotTime, int savedSlots, int successCount, int totalCount, String reason) {
        static Result skipped(String reason) {
            return new Result(null, 0, 0, 0, reason);
        }
    }
}
