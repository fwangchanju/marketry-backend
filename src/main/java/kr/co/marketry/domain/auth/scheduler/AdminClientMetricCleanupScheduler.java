package kr.co.marketry.domain.auth.scheduler;

import java.time.LocalDate;
import java.time.ZoneId;
import kr.co.marketry.domain.auth.repository.AdminDashboardMetricRepository;
import kr.co.marketry.domain.auth.service.LoginFunnelService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 익명 운영 지표(화면 기록·로그인 단계)는 최근 30일만 보관한다. */
@Component
@RequiredArgsConstructor
public class AdminClientMetricCleanupScheduler {
    private final AdminDashboardMetricRepository repository;
    private final LoginFunnelService loginFunnelService;

    @Scheduled(cron = "0 20 4 * * *", zone = "Asia/Seoul")
    public void purgeOldMetrics() {
        LocalDate before = LocalDate.now(ZoneId.of("Asia/Seoul")).minusDays(29);
        repository.purgeBefore(before);
        loginFunnelService.purgeBefore(before);
    }
}
