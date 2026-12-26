package kr.co.marketry.domain.stock.scheduler;

import kr.co.marketry.domain.stock.service.OvernightIndicatorService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.Schedules;
import org.springframework.stereotype.Component;

/**
 * 간밤 지표를 월 20:04부터 토 08:59까지 밤마다 5분 간격으로 다시 받는다. 같은 야후를 쓰는 미국(2·7분)·일본(3·8분) 수집과 겹치지 않게 했다. 밤은 08시에
 * 끝나지만 시세가 늦게 와서 한 시간 더 받는다. 서버 시작 때는 StartupRunner가 한 번 받는다.
 */
@Component
@RequiredArgsConstructor
public class OvernightIndicatorScheduler {
    private final OvernightIndicatorService overnightIndicatorService;

    @Schedules({
        @Scheduled(cron = "${overnight-indicator.evening-cron:0 4/5 20-23 * * MON-FRI}", zone = "Asia/Seoul"),
        @Scheduled(cron = "${overnight-indicator.morning-cron:0 4/5 0-8 * * TUE-SAT}", zone = "Asia/Seoul")
    })
    public void refresh() {
        overnightIndicatorService.refresh();
    }
}
