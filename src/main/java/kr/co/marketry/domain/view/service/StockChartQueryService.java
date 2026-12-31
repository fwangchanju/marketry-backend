package kr.co.marketry.domain.view.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.SectorPriceSnapshot;
import kr.co.marketry.domain.stock.entity.StockDailyPrice;
import kr.co.marketry.domain.stock.enums.ExchangeType;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.repository.SectorPriceSnapshotRepository;
import kr.co.marketry.domain.stock.repository.StockDailyPriceRepository;
import kr.co.marketry.domain.stock.service.PriceAdjustmentService;
import kr.co.marketry.domain.view.dto.StockDailyCandle;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class StockChartQueryService {
    public static final int MAX_DAYS = 3650;
    private static final String JAPAN_MARKET = "JAPAN";
    private static final String USA_MARKET = "USA";
    private static final String TAIWAN_MARKET = "TAIWAN";
    // 장중 임시 봉은 정규장(한국 KRX·일본 도쿄 모두 09:00~15:30, 한국 시각) 5분 시세로만 만든다. 한국 시간외·NXT 값은 쓰지 않는다.
    private static final LocalTime REGULAR_OPEN = LocalTime.of(9, 0);
    private static final LocalTime REGULAR_CLOSE = LocalTime.of(15, 30);
    // 미국 정규장 — 미국 5분 시세의 저장 시각은 뉴욕 현지 시각이라 서머타임과 관계없이 같다. 프리마켓·애프터마켓 값은 쓰지 않는다.
    private static final LocalTime USA_REGULAR_OPEN = LocalTime.of(9, 30);
    private static final LocalTime USA_REGULAR_CLOSE = LocalTime.of(16, 0);
    // 대만 정규장은 09:00~13:30이고 5분 시세의 저장 시각은 타이베이 현지 시각이다.
    private static final LocalTime TAIWAN_REGULAR_CLOSE = LocalTime.of(13, 30);
    // 임시 봉을 찾을 5분 시세 범위 — 주말·휴일을 건너도 마지막 거래일이 들어오게 며칠 넉넉히 본다.
    private static final int INTRADAY_LOOKBACK_DAYS = 5;
    private static final BigDecimal MIN_DAILY_RATIO = new BigDecimal("0.69");
    private static final BigDecimal MAX_DAILY_RATIO = new BigDecimal("1.31");

    private final StockDailyPriceRepository stockDailyPriceRepository;
    private final OverseasStockDailyRepository overseasStockDailyRepository;
    private final SectorPriceSnapshotRepository sectorPriceSnapshotRepository;
    private final OverseasStockQuoteRepository overseasStockQuoteRepository;
    private final PriceAdjustmentService priceAdjustmentService;

    /**
     * 최근 days일 안의 KRX 정규장 일봉을 오래된 날부터 준다. 거래정지일의 0 가격은 차트를 깨므로 뺀다. 아직 일봉이 저장되지 않은 최근
     * 거래일(장중)은 5분 시세로 만든 임시 봉을 끝에 붙인다. 저장값은 원주가이고, 분할·병합·감자 앞의 가격과 거래량은 보여 줄 때 지금 기준으로
     * 맞춘다(수정주가, 2026-12-16 사용자 결정).
     */
    public List<StockDailyCandle> getDailyCandles(String stockCode, int days) {
        LocalDate startDate = LocalDate.now(Zone.KST.zoneId()).minusDays(Math.min(days, MAX_DAYS));
        List<StockDailyCandle> candles = stockDailyPriceRepository
                .findByStockCodeAndExchangeTypeAndTradeDateGreaterThanEqualOrderByTradeDateAsc(
                        stockCode, ExchangeType.KRX, startDate)
                .stream()
                .filter(price -> price.getClosePrice().signum() > 0)
                .map(StockChartQueryService::toCandle)
                .toList();
        candles = adjustForSplits(candles, priceAdjustmentService.eventsOf(stockCode));
        List<SectorPriceSnapshot> snapshots =
                sectorPriceSnapshotRepository.findByMarketTypeInAndStockCodeAndSnapshotTimeAfterOrderBySnapshotTimeAsc(
                        List.of(Market.KOSPI, Market.KOSDAQ), stockCode, intradaySince());
        if (snapshots.isEmpty() == false) {
            candles = adjustForTodaySplit(candles, snapshots.get(snapshots.size() - 1));
        }
        List<IntradayPrice> intraday = snapshots.stream()
                .map(snapshot -> new IntradayPrice(snapshot.getSnapshotTime(), snapshot.getCurrentPrice()))
                .toList();
        return withProvisional(candles, intraday, REGULAR_OPEN);
    }

    /**
     * 최근 days일 안의 일본 종목 일봉을 오래된 날부터 준다. 아직 일봉이 저장되지 않은 최근 거래일은 5분 시세로 만든 임시 봉을 붙인다. 시세가 약 20분
     * 늦게 와도 저장 시각은 체결 시각이므로 09:00부터 쓴다(2026-11-24 사용자 결정).
     */
    public List<StockDailyCandle> getJapanDailyCandles(String stockCode, int days) {
        List<OverseasStockQuote> quotes =
                overseasStockQuoteRepository.findAllByIdMarketAndIdStockCodeAndIdSnapshotTimeAfter(
                        JAPAN_MARKET, stockCode, intradaySince());
        List<IntradayPrice> intraday = quotes.stream()
                .map(quote -> new IntradayPrice(quote.getId().getSnapshotTime(), quote.getCurrentPrice()))
                .toList();
        List<StockDailyCandle> candles =
                markIntradayCandle(getOverseasDailyCandles(JAPAN_MARKET, stockCode, days), quotes);
        return withProvisional(candles, intraday, REGULAR_OPEN);
    }

    /**
     * 장중에는 5분 수집이 야후의 오늘 일봉(실제 시가·고가·저가·거래량)을 일봉 표에 미리 넣는다. 저녁 종가 확인이 끝나기 전의 그 줄은
     * 아직 확정되지 않았으므로 임시 봉으로 표시한다. 종가 확인이 끝나면 그날 15:30 시세에 확인 표시가 붙는다.
     */
    static List<StockDailyCandle> markIntradayCandle(List<StockDailyCandle> candles, List<OverseasStockQuote> quotes) {
        if (candles.isEmpty()) return candles;
        StockDailyCandle last = candles.get(candles.size() - 1);
        boolean confirmed = quotes.stream()
                .filter(quote -> quote.getId().getSnapshotTime().toLocalDate().equals(last.date()))
                .anyMatch(quote -> Boolean.TRUE.equals(quote.getCloseVerified()));
        boolean collectedThatDay = quotes.stream()
                .anyMatch(quote -> quote.getId().getSnapshotTime().toLocalDate().equals(last.date()));
        if (confirmed || !collectedThatDay) return candles;
        List<StockDailyCandle> result = new ArrayList<>(candles.subList(0, candles.size() - 1));
        result.add(new StockDailyCandle(
                last.date(), last.open(), last.high(), last.low(), last.close(), last.volume(), true));
        return result;
    }

    /** 분할 등으로 기준가가 바뀐 날보다 앞선 봉의 가격에 비율을 곱하고 거래량은 나눈다. events는 오래된 날부터다. */
    static List<StockDailyCandle> adjustForSplits(
            List<StockDailyCandle> candles, List<PriceAdjustmentService.Event> events) {
        if (events.isEmpty()) return candles;
        List<StockDailyCandle> result = new ArrayList<>(candles);
        BigDecimal factor = BigDecimal.ONE;
        int event = events.size() - 1;
        for (int index = candles.size() - 1; index >= 0; index--) {
            StockDailyCandle candle = candles.get(index);
            while (event >= 0 && events.get(event).date().isAfter(candle.date())) {
                factor = factor.multiply(events.get(event).factor(), MathContext.DECIMAL64);
                event--;
            }
            result.set(index, adjusted(candle, factor));
        }
        return result;
    }

    /**
     * 분할 당일은 그날 일봉이 다음 날 새벽에 저장돼 비율을 아직 모른다. 5분 시세의 기준가(현재가 − 전일 대비)가 마지막 일봉 종가와 하루 제한폭(30%)
     * 넘게 다르면 분할로 보고 앞의 봉을 맞춘다. 작은 차이는 일봉이 저장되면 맞춰진다.
     */
    static List<StockDailyCandle> adjustForTodaySplit(List<StockDailyCandle> candles, SectorPriceSnapshot latest) {
        if (candles.isEmpty()) return candles;
        StockDailyCandle last = candles.get(candles.size() - 1);
        BigDecimal base = latest.getCurrentPrice().subtract(latest.getChangeValue());
        if (latest.getSnapshotTime().toLocalDate().isAfter(last.date()) == false
                || base.signum() <= 0
                || last.close().signum() <= 0) {
            return candles;
        }
        BigDecimal factor = base.divide(last.close(), MathContext.DECIMAL64);
        if (factor.compareTo(MIN_DAILY_RATIO) >= 0 && factor.compareTo(MAX_DAILY_RATIO) <= 0) return candles;
        return candles.stream().map(candle -> adjusted(candle, factor)).toList();
    }

    private static StockDailyCandle adjusted(StockDailyCandle candle, BigDecimal factor) {
        if (factor.compareTo(BigDecimal.ONE) == 0) return candle;
        return new StockDailyCandle(
                candle.date(),
                adjustedPrice(candle.open(), factor),
                adjustedPrice(candle.high(), factor),
                adjustedPrice(candle.low(), factor),
                adjustedPrice(candle.close(), factor),
                BigDecimal.valueOf(candle.volume())
                        .divide(factor, 0, RoundingMode.HALF_UP)
                        .longValue(),
                candle.provisional());
    }

    private static BigDecimal adjustedPrice(BigDecimal price, BigDecimal factor) {
        return price.multiply(factor).setScale(2, RoundingMode.HALF_UP);
    }

    private static LocalDateTime intradaySince() {
        return LocalDate.now(Zone.KST.zoneId())
                .minusDays(INTRADAY_LOOKBACK_DAYS)
                .atStartOfDay();
    }

    record IntradayPrice(LocalDateTime time, BigDecimal price) {}

    /**
     * 5분 시세 중 가장 최근 거래일이 마지막 일봉보다 뒤면, 그날 정규장 값으로 임시 봉(첫 값·최고·최저·마지막 값, 거래량 0)을 만들어 붙인다. 같은
     * 시각에 값이 여럿이면(거래소별 행) 시각 순서대로 다 쓴다.
     */
    static List<StockDailyCandle> withProvisional(
            List<StockDailyCandle> candles, List<IntradayPrice> intraday, LocalTime firstTime) {
        return withProvisional(candles, intraday, firstTime, REGULAR_CLOSE);
    }

    private static List<StockDailyCandle> withProvisional(
            List<StockDailyCandle> candles, List<IntradayPrice> intraday, LocalTime firstTime, LocalTime lastTime) {
        TreeMap<LocalDate, List<IntradayPrice>> byDate = new TreeMap<>();
        for (IntradayPrice point : intraday) {
            LocalTime time = point.time().toLocalTime();
            if (point.price() == null || point.price().signum() <= 0) continue;
            if (time.isBefore(firstTime) || time.isAfter(lastTime)) continue;
            byDate.computeIfAbsent(point.time().toLocalDate(), date -> new ArrayList<>())
                    .add(point);
        }
        if (byDate.isEmpty()) return candles;
        LocalDate latestDate = byDate.lastKey();
        LocalDate lastCandleDate =
                candles.isEmpty() ? null : candles.get(candles.size() - 1).date();
        if (lastCandleDate != null && !latestDate.isAfter(lastCandleDate)) return candles;
        List<IntradayPrice> day = byDate.get(latestDate);
        day.sort(Comparator.comparing(IntradayPrice::time));
        BigDecimal high = day.stream()
                .map(IntradayPrice::price)
                .max(BigDecimal::compareTo)
                .orElseThrow();
        BigDecimal low = day.stream()
                .map(IntradayPrice::price)
                .min(BigDecimal::compareTo)
                .orElseThrow();
        List<StockDailyCandle> result = new ArrayList<>(candles);
        result.add(new StockDailyCandle(
                latestDate,
                day.get(0).price(),
                high,
                low,
                day.get(day.size() - 1).price(),
                0,
                true));
        return result;
    }

    /**
     * 최근 days일 안의 미국 종목 일봉을 오래된 날부터 준다. 종가 수집이 그날 일봉을 저장하기 전(장중)에는 정규장 5분 시세로 만든 임시 봉을
     * 붙인다(2026-12-16 사용자 결정). 5분 시세에는 시가·고가·저가·거래량이 없어 한국처럼 근사값이고 거래량은 0이다.
     */
    public List<StockDailyCandle> getUsaDailyCandles(String stockCode, int days) {
        List<IntradayPrice> intraday =
                overseasStockQuoteRepository
                        .findAllByIdMarketAndIdStockCodeAndIdSnapshotTimeAfter(USA_MARKET, stockCode, intradaySince())
                        .stream()
                        .map(quote -> new IntradayPrice(quote.getId().getSnapshotTime(), quote.getCurrentPrice()))
                        .toList();
        List<StockDailyCandle> candles = withProvisional(
                getOverseasDailyCandles(USA_MARKET, stockCode, days), intraday, USA_REGULAR_OPEN, USA_REGULAR_CLOSE);
        return withAwaitingOpen(candles, intraday, USA_REGULAR_OPEN);
    }

    /**
     * 프리마켓 시세만 있고 정규장 봉이 아직 없는 날이면 앞 봉의 종가 높이로 칸 하나를 붙인다. 화면은 이 칸을 가로선으로 그려 마지막 봉이 오늘 봉처럼
     * 보이지 않게 한다(2027-01-01 사용자 결정). 프리마켓 가격은 쓰지 않는다.
     */
    static List<StockDailyCandle> withAwaitingOpen(
            List<StockDailyCandle> candles, List<IntradayPrice> intraday, LocalTime openTime) {
        if (candles.isEmpty()) return candles;
        StockDailyCandle last = candles.get(candles.size() - 1);
        LocalDateTime latest = intraday.stream()
                .map(IntradayPrice::time)
                .max(Comparator.naturalOrder())
                .orElse(null);
        if (latest == null
                || !latest.toLocalDate().isAfter(last.date())
                || !latest.toLocalTime().isBefore(openTime)) {
            return candles;
        }
        BigDecimal close = last.close();
        List<StockDailyCandle> result = new ArrayList<>(candles);
        result.add(new StockDailyCandle(latest.toLocalDate(), close, close, close, close, 0, true, true));
        return result;
    }

    /** 최근 days일 안의 대만 종목 일봉을 오래된 날부터 준다. 거래소 종가가 저장되기 전(장중)에는 5분 시세로 만든 임시 봉을 붙인다. */
    public List<StockDailyCandle> getTaiwanDailyCandles(String stockCode, int days) {
        List<IntradayPrice> intraday = overseasStockQuoteRepository
                .findAllByIdMarketAndIdStockCodeAndIdSnapshotTimeAfter(TAIWAN_MARKET, stockCode, intradaySince())
                .stream()
                .map(quote -> new IntradayPrice(quote.getId().getSnapshotTime(), quote.getCurrentPrice()))
                .toList();
        return withProvisional(
                getOverseasDailyCandles(TAIWAN_MARKET, stockCode, days), intraday, REGULAR_OPEN, TAIWAN_REGULAR_CLOSE);
    }

    private List<StockDailyCandle> getOverseasDailyCandles(String market, String stockCode, int days) {
        LocalDate startDate = LocalDate.now(Zone.KST.zoneId()).minusDays(Math.min(days, MAX_DAYS));
        return overseasStockDailyRepository
                .findByIdMarketAndIdStockCodeAndIdTradeDateGreaterThanEqualOrderByIdTradeDateAsc(
                        market, stockCode, startDate)
                .stream()
                .map(StockChartQueryService::toCandle)
                .toList();
    }

    private static StockDailyCandle toCandle(OverseasStockDaily price) {
        return new StockDailyCandle(
                price.getId().getTradeDate(),
                price.getOpenPrice(),
                price.getHighPrice(),
                price.getLowPrice(),
                price.getClosePrice(),
                price.getVolume());
    }

    private static StockDailyCandle toCandle(StockDailyPrice price) {
        return new StockDailyCandle(
                price.getTradeDate(),
                price.getOpenPrice(),
                price.getHighPrice(),
                price.getLowPrice(),
                price.getClosePrice(),
                price.getVolume());
    }
}
