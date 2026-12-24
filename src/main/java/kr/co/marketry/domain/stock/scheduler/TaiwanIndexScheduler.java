package kr.co.marketry.domain.stock.scheduler;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.concurrent.TimeUnit;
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
 * 한 시간쯤 더 받는다. 서버가 켜질 때도 가장 최근 거래일 값을 한 번 받아 꺼져 있던 동안의 빈칸을 채운다. 종목 종가 수집과 따로 돌아 서로 영향을 주지 않는다.
 */
@Slf4j
@Component
public class TaiwanIndexScheduler {
    private static final long STARTUP_DELAY_SECONDS = 20;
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
    public synchronized void collect() {
        collect(KstClock.now());
    }

    // 켜진 뒤 한 번만 돈다. 실패해도 장중이면 다음 정규 회차가 이어 받으므로 알리지 않는다.
    @Scheduled(initialDelay = STARTUP_DELAY_SECONDS, timeUnit = TimeUnit.SECONDS)
    public synchronized void collectOnStartup() {
        if (collectEnabled == false) {
            return;
        }
        try {
            int saved = collector.collectLatest(Instant.now());
            log.info("[대만지수] 시작 뒤 최근 거래일 저장 | context : {}", saved);
        } catch (RuntimeException failure) {
            log.warn("[대만지수] 시작 뒤 최근 거래일 받기 실패", failure);
        }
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
