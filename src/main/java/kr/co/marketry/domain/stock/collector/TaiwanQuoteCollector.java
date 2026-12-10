package kr.co.marketry.domain.stock.collector;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.DayPrice;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.IndexBar;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.PriceEvent;
import kr.co.marketry.domain.stock.service.TaiwanQuoteWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 대만 시세를 마지막으로 저장한 날 다음부터 하루씩 순서대로 받아 저장한다. 매일 수집과 과거 받기가 같은 코드를 쓴다. */
@Component
@RequiredArgsConstructor
public class TaiwanQuoteCollector {
    public static final String BUSY = "다른 받기가 도는 중입니다";

    private final TaiwanExchangeClient client;
    private final TaiwanQuoteWriter writer;
    private final ReentrantLock lock = new ReentrantLock();

    /** 저장한 시세가 있을 때만 그 다음 날부터 오늘까지 받는다. 다른 받기가 도는 중이면 아무것도 하지 않는다. */
    public Result collectNew() {
        Optional<LocalDate> lastSaved = writer.lastSavedDay();
        if (lastSaved.isEmpty()) {
            return Result.none("과거 시세를 먼저 받아야 합니다");
        }
        LocalDate today = KstClock.now().toLocalDate();
        if (lastSaved.get().isBefore(today) == false) {
            return Result.none("오늘 시세를 이미 저장했습니다");
        }
        return collect(lastSaved.get().plusDays(1), today, ignored -> {});
    }

    /** from부터 to까지 받되 이미 저장한 날은 건너뛴다. 한 날이라도 실패하면 예외를 던지고, 다음에 부르면 그날부터 이어진다. */
    public Result collect(LocalDate from, LocalDate to, Consumer<LocalDate> onSaved) {
        if (lock.tryLock() == false) {
            return Result.none(BUSY);
        }
        try {
            LocalDate start = writer.lastSavedDay()
                    .map(saved -> saved.plusDays(1))
                    .filter(next -> next.isAfter(from))
                    .orElse(from);
            List<LocalDate> saved = new ArrayList<>();
            for (YearMonth month = YearMonth.from(start);
                    month.isAfter(YearMonth.from(to)) == false;
                    month = month.plusMonths(1)) {
                List<IndexBar> days = client.fetchIndexBars(month).stream()
                        .filter(bar -> bar.date().isBefore(start) == false
                                && bar.date().isAfter(to) == false)
                        .toList();
                if (days.isEmpty()) {
                    continue;
                }
                // 휴장일 사이에 잡힌 배당락을 놓치지 않게 첫 거래일이 아니라 마지막 저장일 다음 날부터 받는다.
                LocalDate eventsFrom = writer.lastSavedDay()
                        .map(last -> last.plusDays(1))
                        .filter(next -> next.isBefore(start) == false)
                        .orElse(start);
                Map<LocalDate, List<PriceEvent>> events = eventsByTradingDay(eventsFrom, days);
                for (IndexBar day : days) {
                    Map<String, DayPrice> prices = client.fetchDayPrices(day.date());
                    if (prices.isEmpty()) {
                        return new Result(saved, day.date() + " 시세가 아직 없습니다", true);
                    }
                    writer.save(day, prices, events.getOrDefault(day.date(), List.of()));
                    saved.add(day.date());
                    onSaved.accept(day.date());
                }
            }
            return new Result(saved, saved.isEmpty() ? "새 거래일이 없습니다" : null, false);
        } finally {
            lock.unlock();
        }
    }

    /** 태풍 등으로 쉰 날에 잡혀 있던 배당락은 다음 거래일에 적용된다. */
    private Map<LocalDate, List<PriceEvent>> eventsByTradingDay(LocalDate from, List<IndexBar> days) {
        Map<LocalDate, List<PriceEvent>> byDay = new HashMap<>();
        for (PriceEvent event : client.fetchPriceEvents(from, days.getLast().date())) {
            days.stream()
                    .map(IndexBar::date)
                    .filter(day -> day.isBefore(event.date()) == false)
                    .findFirst()
                    .ifPresent(day -> byDay.computeIfAbsent(day, ignored -> new ArrayList<>())
                            .add(event));
        }
        return byDay;
    }

    /** waiting은 거래일인데 종목 시세가 아직 올라오지 않았다는 뜻이다. */
    public record Result(List<LocalDate> savedDays, String reason, boolean waiting) {
        static Result none(String reason) {
            return new Result(List.of(), reason, false);
        }
    }
}
