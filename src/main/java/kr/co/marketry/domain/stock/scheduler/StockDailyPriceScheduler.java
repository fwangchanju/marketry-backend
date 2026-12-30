package kr.co.marketry.domain.stock.scheduler;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.common.event.DailyPriceCollectionFailedEvent;
import kr.co.marketry.domain.stock.collector.StockDailyPriceCollector;
import kr.co.marketry.domain.stock.service.PriceAdjustmentService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Profile("prod")
public class StockDailyPriceScheduler {
    static final String DEADLINE_REASON = "일봉 수집을 제한 시간 내에 완료하지 못했습니다";
    static final String INCOMPLETE_REASON = "재시도 후에도 수집하지 못한 종목이 있습니다";

    private final StockDailyPriceCollector collector;
    private final PriceAdjustmentService priceAdjustments;
    private final ApplicationEventPublisher events;
    private final LocalTime stopTime;
    private final Clock clock;
    private volatile LocalDate notifiedDate;

    @Autowired
    public StockDailyPriceScheduler(
            StockDailyPriceCollector collector,
            PriceAdjustmentService priceAdjustments,
            ApplicationEventPublisher events,
            @Value("${daily-price.stop-time:05:50}") LocalTime stopTime) {
        this(collector, priceAdjustments, events, stopTime, Clock.system(Zone.KST.zoneId()));
    }

    StockDailyPriceScheduler(
            StockDailyPriceCollector collector,
            PriceAdjustmentService priceAdjustments,
            ApplicationEventPublisher events,
            LocalTime stopTime,
            Clock clock) {
        this.collector = collector;
        this.priceAdjustments = priceAdjustments;
        this.events = events;
        this.stopTime = stopTime;
        this.clock = clock;
    }

    @Scheduled(cron = "${daily-price.cron:0 0 5 * * *}", zone = "Asia/Seoul")
    public void collect() {
        collect(LocalDate.now(clock));
    }

    /**
     * 수집이 끝났어야 할 시각에 전날 일봉이 실제로 저장됐는지 센다. 키움이 모든 종목에 빈 값을 주면 수집은 정상으로 끝나고, 배포나 서버 중단으로 끊기면
     * 그 자리에서 알릴 수 없어서 저장 결과로 확인한다.
     */
    @Scheduled(cron = "${daily-price.check-cron:0 0 6 * * *}", zone = "Asia/Seoul")
    public void checkSaved() {
        checkSaved(LocalDate.now(clock));
    }

    void checkSaved(LocalDate executionDate) {
        LocalDate date = executionDate.minusDays(1);
        // 수집이 끝나면서 이미 알린 날은 다시 알리지 않는다.
        if (date.equals(notifiedDate)) {
            return;
        }
        try {
            collector
                    .countSaved(date)
                    .filter(count -> count.enough() == false)
                    .ifPresent(count -> notifyFailure(
                            date,
                            "저장된 일봉이 모자랍니다(수집 중단 또는 빈 응답): " + count.saved() + "/" + count.expected() + "종목",
                            List.of()));
        } catch (RuntimeException failure) {
            log.error(
                    "[일봉 저장 확인 실패] | context : {}|{}", date, failure.getClass().getSimpleName());
            notifyFailure(date, "저장 확인 실패: " + failure.getClass().getSimpleName(), List.of());
        }
    }

    private void notifyFailure(LocalDate date, String reason, List<String> failedStocks) {
        notifiedDate = date;
        events.publishEvent(new DailyPriceCollectionFailedEvent(date, reason, failedStocks));
    }

    public void collect(LocalDate executionDate) {
        collectAndNotify(executionDate);
        reloadPriceAdjustments();
    }

    // 수집이 중간에 끝나도 저장된 종목이 있을 수 있어 결과와 상관없이 다시 읽는다.
    private void reloadPriceAdjustments() {
        try {
            priceAdjustments.reload();
        } catch (RuntimeException failure) {
            log.warn(
                    "[일봉 수집 뒤 분할 목록 다시 읽기 실패] | context : {}",
                    failure.getClass().getSimpleName());
        }
    }

    private void collectAndNotify(LocalDate executionDate) {
        // 직전 거래일로 되돌리지 않는다. 토요일도 실행해야 금요일 데이터를 회수할 수 있다.
        LocalDate date = executionDate.minusDays(1);
        Instant deadline =
                executionDate.atTime(stopTime).atZone(Zone.KST.zoneId()).toInstant();
        StockDailyPriceCollector.Result result;
        try {
            result = collector.collect(date, List.of(), deadline);
        } catch (RuntimeException failure) {
            log.error(
                    "[일봉 수집 실행 실패] | context : {}|{}", date, failure.getClass().getSimpleName());
            notifyFailure(date, "수집 실행 실패: " + failure.getClass().getSimpleName(), List.of());
            return;
        }
        log.info(
                "[일봉 수집 종료] | context : {}|{}|{}|{}|{}",
                date,
                result.status(),
                result.passes(),
                result.attempts(),
                result.inserted());
        switch (result.status()) {
            case INCOMPLETE ->
                notifyFailure(
                        date,
                        INCOMPLETE_REASON,
                        result.failures().stream().map(this::createFailureLine).toList());
            // 제한 시간 초과는 남은 대상 집계 없이 문구만 알린다.
            case DEADLINE -> notifyFailure(date, DEADLINE_REASON, List.of());
            // 중단은 06:00 저장 확인에서 알린다.
            case COMPLETE, HOLIDAY, INTERRUPTED -> {}
        }
    }

    private String createFailureLine(StockDailyPriceCollector.FailedStock stock) {
        return stock.stockCode() + "(" + stock.stockName() + ") "
                + stock.exchanges().stream().map(Enum::name).toList();
    }
}
