package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import kr.co.marketry.domain.stock.enums.ExchangeType;
import kr.co.marketry.domain.stock.repository.StockDailyPriceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 기간 등락률의 기준가를 맞출 비율. 분할·병합·감자처럼 기준가가 바뀐 날의 비율을 기간 안에서 곱한다. 예: 50대 1 분할이면 0.02. 배당락처럼
 * 기준가가 그대로인 날은 비율이 1이라 빠진다.
 *
 * <p>전체 일봉을 훑어 구하므로 일봉 최신 날짜가 바뀔 때와 새벽 일봉 수집이 끝났을 때만 다시 읽는다.
 */
@Service
@RequiredArgsConstructor
public class PriceAdjustmentService {
    private final StockDailyPriceRepository repository;

    private volatile Cached cached;

    /** from 다음 날부터 to까지의 비율. 비율이 1인 종목은 없다. */
    public Map<String, BigDecimal> factorsBetween(LocalDate from, LocalDate to) {
        Map<String, BigDecimal> factors = new HashMap<>();
        events().forEach((stockCode, stockEvents) -> {
            BigDecimal factor = BigDecimal.ONE;
            for (Event event : stockEvents) {
                if (event.date().isAfter(from) && event.date().isAfter(to) == false) {
                    factor = factor.multiply(event.factor(), MathContext.DECIMAL64);
                }
            }
            if (factor.compareTo(BigDecimal.ONE) != 0) {
                factors.put(stockCode, factor);
            }
        });
        return factors;
    }

    /** 한 종목의 기준가가 바뀐 날과 비율을 오래된 날부터 준다. 그날보다 앞선 가격에 비율을 곱하면 그날 기준으로 이어진다. */
    public List<Event> eventsOf(String stockCode) {
        return events().getOrDefault(stockCode, List.of());
    }

    /** 전체를 훑는 데 몇 초가 걸려, 일봉이 새로 쌓인 뒤 처음 차트를 여는 사람이 기다리지 않게 미리 읽어 둔다. 바뀐 것이 없으면 날짜만 확인한다. */
    @Scheduled(initialDelay = 1, fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    public void warmUp() {
        events();
    }

    /**
     * 일봉을 다 받은 뒤 다시 읽는다. 수집은 종목마다 저장하며 십여 분 걸려서, 그 사이에 읽은 목록에는 아직 저장되지 않은 종목의 분할이 빠져 있는데 최신
     * 날짜는 이미 같다. 읽지 못하면 비운 채로 두어 다음 조회나 {@link #warmUp}이 다시 읽는다.
     */
    public synchronized void reload() {
        cached = null;
        events();
    }

    // 수집 중에 시작한 조회가 reload보다 늦게 끝나 덜 받은 목록으로 덮지 않게 한 번에 하나만 읽는다.
    private synchronized Map<String, List<Event>> load(LocalDate latest) {
        Cached current = cached;
        if (current != null && current.latest() != null && current.latest().equals(latest)) {
            return current.events();
        }
        Map<String, List<Event>> loaded = new HashMap<>();
        for (var row : repository.findPriceAdjustments()) {
            loaded.computeIfAbsent(row.getStockCode(), ignored -> new ArrayList<>())
                    .add(new Event(row.getTradeDate(), row.getFactor()));
        }
        cached = new Cached(latest, loaded);
        return loaded;
    }

    private Map<String, List<Event>> events() {
        LocalDate latest = repository
                .findLatestTradeDateBefore(ExchangeType.KRX, LocalDate.of(9999, 1, 1))
                .orElse(null);
        Cached current = cached;
        if (current != null && current.latest() != null && current.latest().equals(latest)) {
            return current.events();
        }
        return load(latest);
    }

    public record Event(LocalDate date, BigDecimal factor) {}

    private record Cached(LocalDate latest, Map<String, List<Event>> events) {}
}
