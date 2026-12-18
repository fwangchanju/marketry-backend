package kr.co.marketry.domain.stock.scheduler;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import kr.co.marketry.common.event.DailyPriceCollectionFailedEvent;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.stock.collector.UsaCloseReconciler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 미국 장이 끝난 다음 한국 날짜 12:00~13:50에 10분마다 그 거래일(한국 날짜의 전날) 종가를 야후 일봉으로 확인해 종가 줄을 확정 종가로 보정하고 빠진 종목을 채운다.
 * 마지막 시도까지 못 채운 종목이 있으면 한 번 알린다. 휴장일처럼 종가 줄이 없는 날은 조용히 건너뛴다. 일본 종가 확인과 같은 방식이다.
 * 야후 요청이 일본·미국 장중 수집과 겹치지 않게 일본 점심시간에 시작한다(2026-12-11).
 * 첫 시도(12:00)에는 전 거래일에 못 끝낸 종목도 한 번 더 확인한다. 야후가 그날 일봉 종가를 비워 줬다가 나중에 채우는 종목이 있어서다(2026-12-17).
 * 이 재확인은 한 번뿐이라 남은 종목이 있으면 바로 한 번 알린다.
 */
@Slf4j
@Component
@Profile("prod")
@RequiredArgsConstructor
public class UsaCloseReconciliationScheduler {
    private static final LocalTime FINAL_ATTEMPT_TIME = LocalTime.of(13, 50);
    private static final LocalTime FIRST_ATTEMPT_TIME = LocalTime.of(12, 0);

    private final UsaCloseReconciler reconciler;
    private final ApplicationEventPublisher events;

    @Scheduled(cron = "${usa-close-reconcile.cron:0 0/10 12-13 * * TUE-SAT}", zone = "Asia/Seoul")
    public void reconcileNoon() {
        reconcileNoon(KstClock.now());
    }

    void reconcileNoon(LocalDateTime now) {
        boolean finalAttempt = now.toLocalTime().isBefore(FINAL_ATTEMPT_TIME) == false;
        LocalDate date = now.toLocalDate().minusDays(1);
        if (now.toLocalTime().isBefore(FIRST_ATTEMPT_TIME.plusMinutes(10))) {
            recheckPrevious(date);
        }
        reconcile(date, finalAttempt);
    }

    /** 전 거래일에 남은 종목을 한 번 더 확인한다. 실패해도 그날 확인은 이어서 한다. */
    void recheckPrevious(LocalDate date) {
        try {
            reconciler.previousCloseDate(date).ifPresent(previous -> reconcile(previous, true, "미국 종가 재확인"));
        } catch (RuntimeException failure) {
            log.error("[미국 종가 재확인 실패] 기준={} 오류={}", date, failure.getClass().getSimpleName());
        }
    }

    void reconcile(LocalDate date, boolean finalAttempt) {
        reconcile(date, finalAttempt, "미국 종가 확인");
    }

    private void reconcile(LocalDate date, boolean finalAttempt, String label) {
        try {
            var result = reconciler.reconcile(date);
            if (result.failures().isEmpty()) {
                log.info("[미국 종가 확인 완료] 날짜={} 보정={}", date, result.saved());
                return;
            }
            if (finalAttempt == false) {
                log.info(
                        "[미국 종가 확인 대기] 날짜={} 남은 종목={} 다음 시도에 다시 확인",
                        date,
                        result.failures().size());
                return;
            }
            log.warn(
                    "[미국 종가 확인 미완료] 날짜={} 보정={} 실패={}",
                    date,
                    result.saved(),
                    result.failures().size());
            events.publishEvent(new DailyPriceCollectionFailedEvent(date, label + " 미완료", result.failures()));
        } catch (RuntimeException failure) {
            log.error("[미국 종가 확인 실패] 날짜={} 오류={}", date, failure.getClass().getSimpleName());
            if (finalAttempt) {
                events.publishEvent(new DailyPriceCollectionFailedEvent(date, label + " 실행 실패", List.of()));
            }
        }
    }
}
