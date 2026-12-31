package kr.co.marketry.domain.stock.scheduler;

import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.EscalateException;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.stock.enums.OvernightIndicator;
import kr.co.marketry.domain.stock.service.OvernightIndicatorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.Schedules;
import org.springframework.stereotype.Component;

/**
 * 간밤 지표를 월 20:04부터 토 08:59까지 밤마다 5분 간격으로 다시 받는다. 같은 야후를 쓰는 미국(2·7분)·일본(3·8분) 수집과 겹치지 않게 했다. 밤은 08시에
 * 끝나지만 시세가 늦게 와서 한 시간 더 받는다. 서버 시작 때는 StartupRunner가 한 번 받는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OvernightIndicatorScheduler {
    private static final String ALERT_SOURCE = "HOME 간밤 지표";

    private final OvernightIndicatorService overnightIndicatorService;
    private final EscalationPublisher escalationPublisher;
    private final ConsecutiveFailureAlert failures = new ConsecutiveFailureAlert();

    @Schedules({
        @Scheduled(cron = "${overnight-indicator.evening-cron:0 4/5 20-23 * * MON-FRI}", zone = "Asia/Seoul"),
        @Scheduled(cron = "${overnight-indicator.morning-cron:0 4/5 0-8 * * TUE-SAT}", zone = "Asia/Seoul")
    })
    public synchronized void refresh() {
        refresh(KstClock.now().toLocalDate());
    }

    /** 못 받은 지표가 있으면 다음 밤까지 기다리지 않고 10분마다 다시 받는다. 모두 받았으면 아무것도 하지 않는다. */
    @Scheduled(cron = "${overnight-indicator.retry-cron:0 1/10 * * * *}", zone = "Asia/Seoul")
    public synchronized void retryMissing() {
        if (overnightIndicatorService.findMissing().isEmpty() == false) {
            refresh(KstClock.now().toLocalDate());
        }
    }

    void refresh(LocalDate today) {
        overnightIndicatorService.refresh();
        List<OvernightIndicator> missing = overnightIndicatorService.findMissing();
        if (missing.isEmpty()) {
            failures.reset();
            return;
        }
        boolean repeated = failures.record(today);
        // HOME이 통째로 비어 있으면 이어서 실패하기를 기다리지 않고 바로 알린다.
        boolean blank = failures.getCount() == 1
                && overnightIndicatorService.findLatest().indicators().isEmpty();
        if (repeated || blank) {
            alert(missing);
        }
    }

    // 알림 실패는 받기를 막지 않는다.
    private void alert(List<OvernightIndicator> missing) {
        try {
            escalationPublisher.report(
                    ALERT_SOURCE, new EscalateException(ErrorCode.OVERNIGHT_INDICATOR_COLLECT_FAILED, missing));
        } catch (RuntimeException alertFailure) {
            log.warn("[간밤지표] 알림 발송 실패", alertFailure);
        }
    }
}
