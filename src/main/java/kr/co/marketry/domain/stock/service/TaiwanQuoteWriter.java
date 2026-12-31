package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.DayPrice;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.IndexBar;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.PriceEvent;
import kr.co.marketry.domain.stock.collector.TaiwanStocks;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 대만 하루치를 저장한다. 날짜 순서대로 한 번씩만 불러야 한다. 감자·액면변경·주식배당이 있는 날은 그 종목의 앞선 가격을 같은 비율로 고치는데, 이미 저장한 날을
 * 다시 저장하면 두 번 고치게 되므로 저장한 날은 거부한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaiwanQuoteWriter {
    public static final String MARKET = "TAIWAN";
    private static final String INDEX_MARKET = "TAIEX";
    private static final LocalTime CLOSE_TIME = LocalTime.of(13, 30);
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);
    private static final int PRICE_SCALE = 2;
    private static final int MIN_COVERAGE_PERCENT = 90;
    // 종목 목록의 주식 수 기준일. 이날까지의 감자·분할은 주식 수에 이미 들어 있어 앞선 시가총액도 함께 고친다.
    static final LocalDate SHARES_AS_OF = LocalDate.of(2026, 12, 9);

    private final OverseasStockQuoteRepository quotes;
    private final OverseasStockDailyRepository dailies;
    private final MarketIndexDailyRepository indexes;
    private final TaiwanStocks stocks;

    /** 거래소 종가를 저장한 마지막 날. 시세 표에는 장중 값도 쌓이므로 종가와 함께만 저장하는 지수 일봉으로 본다. */
    public Optional<LocalDate> lastSavedDay() {
        return indexes.findFirstByIdMarketOrderByIdTradeDateDesc(INDEX_MARKET)
                .map(daily -> daily.getId().getTradeDate());
    }

    @Transactional
    public int save(IndexBar index, Map<String, DayPrice> prices, List<PriceEvent> events) {
        LocalDate day = index.date();
        if (lastSavedDay().filter(saved -> saved.isBefore(day) == false).isPresent()) {
            throw new IllegalStateException("이미 저장한 날입니다: " + day);
        }
        List<OverseasStockQuote> previousDay = lastSavedDay()
                .map(saved -> quotes.findAllByIdMarketAndIdSnapshotTime(MARKET, saved.atTime(CLOSE_TIME)))
                .orElse(List.of());
        long targets = stocks.all().stream()
                .filter(stock -> prices.containsKey(stock.code()))
                .count();
        if (targets == 0 || targets * 100 < (long) previousDay.size() * MIN_COVERAGE_PERCENT) {
            throw new IllegalStateException("대만 시세 종목 수가 모자랍니다: " + targets + "/" + previousDay.size());
        }

        Map<String, PriceEvent> eventByCode = new HashMap<>();
        for (PriceEvent event : events) {
            // 비율을 짐작해 앞 가격을 고치면 되돌리기 어렵다. 저장하지 않고 수집 실패로 알린다.
            if (event.hasFactor() == false) {
                throw new IllegalStateException("대만 배당 숫자를 읽지 못했습니다: " + event.stockCode() + " " + day);
            }
            adjustPast(event, day);
            if (event.hasBase()) {
                correctIntraday(event, day);
            }
            eventByCode.put(event.stockCode(), event);
        }

        Map<String, OverseasStockQuote> previousByCode = new HashMap<>();
        previousDay.forEach(quote -> previousByCode.put(quote.getId().getStockCode(), quote));
        LocalDateTime snapshotTime = day.atTime(CLOSE_TIME);
        LocalDateTime now = KstClock.now();
        List<OverseasStockQuote> quoteRows = new ArrayList<>();
        List<OverseasStockDaily> dailyRows = new ArrayList<>();
        for (TaiwanStocks.Stock stock : stocks.all()) {
            DayPrice price = prices.get(stock.code());
            if (price == null) {
                continue;
            }
            OverseasStockQuote previous = previousByCode.get(stock.code());
            if (previous == null) {
                previous = quotes.findFirstByIdMarketAndIdStockCodeAndIdSnapshotTimeLessThanOrderByIdSnapshotTimeDesc(
                                MARKET, stock.code(), day.atStartOfDay())
                        .orElse(null);
            }
            PriceEvent event = eventByCode.get(stock.code());
            if (isBaseUnknown(event, price)) {
                // 배당락 등으로 기준가가 바뀐 날이라 전 거래일 종가와 비교하면 틀린 등락률이 된다. 그 종목의 이날 시세만 비워 둔다.
                log.warn("[대만종가] 기준가가 없어 이날 시세를 비웁니다 | context : {}|{}", stock.code(), day);
            } else {
                BigDecimal eventBase = event == null ? null : event.base();
                OverseasStockQuote row = toQuote(stock, price, previous, eventBase, snapshotTime);
                if (row != null) {
                    quoteRows.add(row);
                }
            }
            if (price.traded()) {
                dailyRows.add(OverseasStockDaily.create(
                        MARKET,
                        stock.code(),
                        day,
                        price(price.open()),
                        price(price.high()),
                        price(price.low()),
                        price(price.close()),
                        price.volume(),
                        now));
            }
        }
        quotes.saveAll(quoteRows);
        dailies.saveAll(dailyRows);
        indexes.save(MarketIndexDaily.create(
                INDEX_MARKET,
                day,
                price(index.open()),
                price(index.high()),
                price(index.low()),
                price(index.close()),
                index.volume(),
                null,
                now));
        return quoteRows.size();
    }

    /** 기준가가 바뀐 날인데 거래소의 두 자료(배당락 목록·하루 시세) 모두 기준가를 주지 않았는지. */
    private static boolean isBaseUnknown(PriceEvent event, DayPrice price) {
        return event != null && event.hasBase() == false && price.traded() && price.base() == null;
    }

    private void adjustPast(PriceEvent event, LocalDate day) {
        if (event.factor().compareTo(BigDecimal.ONE) == 0) {
            return;
        }
        boolean adjustMarketValue = day.isAfter(SHARES_AS_OF) == false;
        quotes.findAllByIdMarketAndIdStockCode(MARKET, event.stockCode()).stream()
                .filter(quote -> quote.getId().getSnapshotTime().isBefore(day.atStartOfDay()))
                .forEach(quote -> quote.adjustPrice(event.factor(), adjustMarketValue));
        dailies.findAllByIdMarketAndIdStockCode(MARKET, event.stockCode())
                .forEach(daily -> daily.adjustPrice(event.factor()));
    }

    /** 그날 장중에 기준가 변경을 몰라 전 거래일 종가와 비교해 저장한 등락률을 거래소 기준가로 바로잡는다. */
    private void correctIntraday(PriceEvent event, LocalDate day) {
        quotes
                .findAllByIdMarketAndIdStockCodeAndIdSnapshotTimeAfter(MARKET, event.stockCode(), day.atStartOfDay())
                .stream()
                .filter(quote -> quote.getId().getSnapshotTime().toLocalDate().equals(day))
                .forEach(quote -> quote.changeLastPrice(price(event.base())));
    }

    /** 거래가 없던 날은 직전 값을 0%로 잇는다. 직전 값도 없으면 null이다. */
    static OverseasStockQuote toQuote(
            TaiwanStocks.Stock stock,
            DayPrice price,
            OverseasStockQuote previous,
            BigDecimal eventBase,
            LocalDateTime snapshotTime) {
        BigDecimal previousClose = previous == null ? null : previous.getCurrentPrice();
        BigDecimal close = price.traded() ? price(price.close()) : previousClose;
        if (close == null) {
            return null;
        }
        BigDecimal base = close;
        if (price.traded()) {
            base = firstPositive(eventBase, price.base(), previousClose, close);
        }
        // 직전 시가총액에 주가 변화를 곱해 잇는다. 목록의 주식 수가 오래돼도 감자·분할로 튀지 않는다.
        BigDecimal marketValue = previous != null && previousClose.signum() > 0
                ? previous.getTotalMarketValue().multiply(close).divide(previousClose, 0, RoundingMode.HALF_UP)
                : close.multiply(BigDecimal.valueOf(stock.shares())).setScale(0, RoundingMode.HALF_UP);
        return OverseasStockQuote.create(
                new OverseasStockQuoteId(MARKET, stock.code(), snapshotTime),
                close,
                price(base),
                close.subtract(base).multiply(PERCENT).divide(base, PRICE_SCALE, RoundingMode.HALF_UP),
                marketValue);
    }

    private static BigDecimal firstPositive(BigDecimal... values) {
        for (BigDecimal value : values) {
            if (value != null && value.signum() > 0) {
                return value;
            }
        }
        throw new IllegalArgumentException("기준가가 없습니다");
    }

    private static BigDecimal price(BigDecimal value) {
        return value.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
    }
}
