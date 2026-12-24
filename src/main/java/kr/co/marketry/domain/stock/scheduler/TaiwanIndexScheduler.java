package kr.co.marketry.domain.stock.scheduler;

import java.time.LocalDateTime;
import java.time.LocalTime;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.EscalateException;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.stock.collector.TaiwanIndexCollector;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 대만 가권 지수의 장중 값 수집: 월~금 10:07~15:27(한국 시각), 5분 간격. 장은 10:00~14:30이고 야후 시세가 늦게 올 수 있어 마감 뒤에도
 * 한 시간쯤 더 받는다. 종목 종가 수집과 따로 돌아 서로 영향을 주지 않는다.
 */
@Slf4j
@Component
public class TaiwanIndexScheduler {
    private static final LocalTime COLLECT_FROM = LocalTime.of(10, 5);
    private static final LocalTime COLLECT_UNTIL = LocalTime.of(15, 30);

    private final TaiwanIndexCollector collector;
    private final EscalationPublisher escalationPublisher;
    private final boolean collectEnabled;
    private final ConsecutiveFailureAlert failures = new ConsecutiveFailureAlert();

    public TaiwanIndexScheduler(
            TaiwanIndexCollector collector,
            EscalationPublisher escalationPublisher,
            @Value("${taiwan-quote.enabled:false}") boolean collectEnabled) {
        this.collector = collector;
        this.escalationPublisher = escalationPublisher;
        this.collectEnabled = collectEnabled;
    }

    @Scheduled(cron = "${taiwan-index.cron:0 2/5 10-15 * * MON-FRI}", zone = "Asia/Seoul")
    public void collect() {
        collect(KstClock.now());
    }

    void collect(LocalDateTime now) {
        LocalTime clock = now.toLocalTime();
        if (collectEnabled == false || clock.isBefore(COLLECT_FROM) || clock.isAfter(COLLECT_UNTIL)) {
            return;
        }
        try {
            int saved = collector.collect(now.atZone(Zone.KST.zoneId()).toInstant());
            failures.reset();
            log.info("[대만지수] 저장 | context : {}", saved);
        } catch (RuntimeException failure) {
            log.warn("[대만지수] 수집 실패", failure);
            alert(now, failure);
        }
    }

    // 알림 실패는 수집을 막지 않는다.
    private void alert(LocalDateTime now, RuntimeException cause) {
        if (failures.record(now.toLocalDate()) == false) {
            return;
        }
        try {
            escalationPublisher.report("대만 지수", new EscalateException(ErrorCode.TAIWAN_INDEX_COLLECT_FAILED, cause));
        } catch (RuntimeException alertFailure) {
            log.warn("[대만지수] 알림 발송 실패", alertFailure);
        }
    }
}
