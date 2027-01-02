package kr.co.marketry.domain.stock.scheduler;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.EscalateException;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.stock.collector.IndicatorValueCollector;
import kr.co.marketry.domain.stock.collector.MarketEventCollector;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 지표 숫자는 발표 시각(미국 08:30) 직후에만 자주 받는다. 출처의 하루 25번 한도를 넘지 않게 한 번에 열 번까지다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class IndicatorValueScheduler {
    private static final String ALERT_SOURCE = "지표 숫자 수집";
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private final IndicatorValueCollector collector;
    private final MarketEventCollector eventCollector;
    private final EscalationPublisher escalationPublisher;

    // 받은 것은 메모리에만 있어 서버가 켜질 때도 한 번 받는다. 아침에는 나중에 고쳐진 지난 숫자까지 다시 받는다.
    @Scheduled(initialDelay = 1, timeUnit = TimeUnit.MINUTES)
    @Scheduled(cron = "0 25 6 * * *", zone = "Asia/Seoul")
    public void collect() {
        try {
            collector.collect(today().getYear());
        } catch (RuntimeException e) {
            escalationPublisher.report(
                    ALERT_SOURCE, EscalateException.wrap(ErrorCode.MARKET_EVENT_COLLECT_FAILED, e, "BLS"));
        }
    }

    @Scheduled(cron = "0 31-58/3 8 * * MON-FRI", zone = "America/New_York")
    public void collectRelease() {
        LocalDate today = today();
        if (eventCollector.hasMissingValue(today) == false) {
            return;
        }
        try {
            collector.collect(today.getYear());
        } catch (RuntimeException e) {
            log.warn("[발표 직후 지표 숫자 수집 실패, 3분 뒤 다시 받음] | context : {}", today, e);
        }
    }

    private static LocalDate today() {
        return LocalDate.now(Clock.system(NEW_YORK));
    }
}
