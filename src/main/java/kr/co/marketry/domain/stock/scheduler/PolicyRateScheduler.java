package kr.co.marketry.domain.stock.scheduler;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.concurrent.TimeUnit;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.EscalateException;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.stock.collector.MarketEventCollector;
import kr.co.marketry.domain.stock.collector.PolicyRateCollector;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 금리 결정이 나온 뒤 10분마다 발표문을 확인하고, 받으면 멈춘다(2027-01-02 사용자 결정). */
@Slf4j
@Component
@RequiredArgsConstructor
public class PolicyRateScheduler {
    private static final String ALERT_SOURCE = "금리 숫자 수집";
    // 한국은행 통계는 발표 당일 몇 시에 바뀌는지 알려져 있지 않아 넉넉히 둔다.
    private static final Duration RETRY_WINDOW = Duration.ofHours(12);

    private final PolicyRateCollector collector;
    private final MarketEventCollector eventCollector;
    private final EscalationPublisher escalationPublisher;

    // 받은 것은 메모리에만 있어 서버가 켜질 때도 받는다. 아침에는 10분마다 확인하는 동안 놓친 것을 다시 받는다.
    @Scheduled(initialDelay = 1, timeUnit = TimeUnit.MINUTES)
    @Scheduled(cron = "0 25 6 * * *", zone = "Asia/Seoul")
    public void collect() {
        for (MarketEvent decision : eventCollector.findDecisionsWithoutRate(now())) {
            try {
                collector.collect(decision);
            } catch (RuntimeException e) {
                escalationPublisher.report(
                        ALERT_SOURCE,
                        EscalateException.wrap(ErrorCode.MARKET_EVENT_COLLECT_FAILED, e, decision.kind()));
            }
        }
    }

    // 발표는 정각이나 15분 단위라 1분 30초 지나 확인한다.
    @Scheduled(cron = "30 1/10 * * * *", zone = "Asia/Seoul")
    public void collectRelease() {
        OffsetDateTime now = now();
        for (MarketEvent decision : eventCollector.findDecisionsWithoutRate(now)) {
            if (decision.koreaTime().isBefore(now.minus(RETRY_WINDOW))) {
                continue;
            }
            try {
                collector.collect(decision);
            } catch (RuntimeException e) {
                log.warn("[발표 직후 금리 숫자 수집 실패, 10분 뒤 다시 받음] | context : {}", decision.kind(), e);
            }
        }
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(Zone.KST.zoneId());
    }
}
