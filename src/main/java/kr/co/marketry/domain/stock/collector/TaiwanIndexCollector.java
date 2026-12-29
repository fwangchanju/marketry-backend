package kr.co.marketry.domain.stock.collector;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuote;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuoteId;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasIndexQuoteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 대만 가권 지수의 장중 값을 받아 저장한다. 부를 때마다 그날 5분 값을 처음부터 모두 받아 덮어쓰므로, 한 번 놓친 칸은 다음 회차에 채워진다.
 *
 * <p>등락률의 기준은 거래소에서 받아 둔 전 거래일 종가다. 야후가 주는 전일 종가는 며칠 전 값일 때가 있다(2026-12-24에 12/21 종가를 줬다).
 */
@Component
@RequiredArgsConstructor
public class TaiwanIndexCollector {
    static final String INDEX_MARKET = "TAIEX";
    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final LocalTime CLOSE_TIME = LocalTime.of(13, 30);
    private static final int SLOT_MINUTES = 5;
    private static final int CLOSE_LOOKBACK_DAYS = 40;
    private static final int VALUE_SCALE = 2;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);

    private final QuoteSources sources;
    private final MarketIndexDailyRepository closes;
    private final OverseasIndexQuoteRepository quotes;

    /** 저장한 칸 수. 휴장일이나 개장 전이라 오늘 값이 없으면 0이다. */
    public int collect(Instant now) {
        return collectDay(now, fetchPrices(), now.atZone(TAIPEI).toLocalDate());
    }

    /** 가장 최근 거래일의 값을 저장한다. 서버가 꺼져 있던 동안 놓친 값을 장이 끝난 뒤에도 채우려고 켜질 때 한 번 부른다. */
    public int collectLatest(Instant now) {
        List<QuoteSource.PricePoint> prices = fetchPrices();
        if (prices.isEmpty()) {
            return 0;
        }
        return collectDay(now, prices, LocalDate.ofInstant(prices.getLast().time(), TAIPEI));
    }

    private List<QuoteSource.PricePoint> fetchPrices() {
        List<QuoteSource.ExtendedQuote> fetched =
                sources.forTaiwanIndex().fetchIntradayQuotes(List.of(Instrument.index(Country.TW)));
        if (fetched.isEmpty()) {
            throw new IllegalStateException("대만 지수 응답에 값이 없습니다");
        }
        return fetched.getFirst().prices();
    }

    private int collectDay(Instant now, List<QuoteSource.PricePoint> prices, LocalDate day) {
        QuoteSource source = sources.forTaiwanIndex();
        Instrument index = Instrument.index(Country.TW);
        Map<LocalDateTime, BigDecimal> values = valuesOf(prices, day, now);
        if (values.isEmpty()) {
            return 0;
        }
        BigDecimal base = previousClose(source, index, day);
        quotes.saveAll(values.entrySet().stream()
                .map(entry -> toEntity(entry.getKey(), entry.getValue(), base))
                .toList());
        return values.size();
    }

    /**
     * 5분 칸이 끝난 시각의 값. 아직 끝나지 않은 칸은 뺀다. 마감 동시호가 칸(13:30 시작)은 마감 시각에 넣어 그 앞 칸의 값을 덮는다.
     * 휴장일에는 앞 거래일 값이 오므로 그날(day) 값만 쓴다. 야후는 응답 끝에 5분 칸이 아닌 실시간 값(예: 11:21:55)을 붙여 주므로 뺀다.
     */
    static Map<LocalDateTime, BigDecimal> valuesOf(List<QuoteSource.PricePoint> prices, LocalDate day, Instant now) {
        Map<LocalDateTime, BigDecimal> values = new TreeMap<>();
        LocalDateTime close = day.atTime(CLOSE_TIME);
        LocalDateTime current = LocalDateTime.ofInstant(now, TAIPEI);
        for (QuoteSource.PricePoint price : prices) {
            LocalDateTime slotStart = LocalDateTime.ofInstant(price.time(), TAIPEI);
            if (isSlotTime(slotStart) == false) {
                continue;
            }
            LocalDateTime slotEnd = slotStart.plusMinutes(SLOT_MINUTES);
            if (slotStart.toLocalDate().equals(day) == false || slotStart.isAfter(close) || slotEnd.isAfter(current)) {
                continue;
            }
            values.put(slotEnd.isAfter(close) ? close : slotEnd, price.price());
        }
        return values;
    }

    private static boolean isSlotTime(LocalDateTime time) {
        return time.getMinute() % SLOT_MINUTES == 0 && time.getSecond() == 0;
    }

    // 전 거래일 종가를 아직 저장하지 못했으면 이틀 치가 하루 등락률로 보이므로 저장하지 않는다.
    private BigDecimal previousClose(QuoteSource source, Instrument index, LocalDate day) {
        LocalDate from = day.minusDays(CLOSE_LOOKBACK_DAYS);
        LocalDate until = day.minusDays(1);
        List<MarketIndexDaily> saved =
                closes.findByIdMarketAndIdTradeDateBetweenOrderByIdTradeDateAsc(INDEX_MARKET, from, until);
        if (saved.isEmpty()) {
            throw new IllegalStateException("대만 지수의 전 거래일 종가가 없습니다");
        }
        MarketIndexDaily last = saved.getLast();
        LocalDate lastSavedDay = last.getId().getTradeDate();
        // 마지막 저장일 하루만 물으면 야후가 그날 종가를 비워 둔 날에 응답이 통째로 비어 실패한다(2026-12-29에 12/28 종가가 비었다). 넉넉한 기간으로 묻는다.
        boolean missed = source.fetchDailyBars(index, from, until).stream()
                .anyMatch(bar -> bar.date().isAfter(lastSavedDay) && bar.date().isBefore(day));
        if (missed) {
            throw new IllegalStateException("대만 지수의 전 거래일 종가가 아직 저장되지 않았습니다. 마지막 종가: " + lastSavedDay);
        }
        return last.getCloseValue();
    }

    private static OverseasIndexQuote toEntity(LocalDateTime time, BigDecimal price, BigDecimal base) {
        BigDecimal value = price.setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        return OverseasIndexQuote.create(
                new OverseasIndexQuoteId(INDEX_MARKET, time),
                value,
                base,
                value.subtract(base).multiply(PERCENT).divide(base, VALUE_SCALE, RoundingMode.HALF_UP));
    }
}
