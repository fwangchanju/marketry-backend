package kr.co.marketry.domain.auth.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import kr.co.marketry.domain.auth.dto.AdminBotDayCountResponse;
import kr.co.marketry.domain.auth.dto.AdminBotNameCountResponse;
import kr.co.marketry.domain.auth.dto.AdminDailyAccessResponse;
import kr.co.marketry.domain.auth.dto.AdminDashboardMetricResponse;
import kr.co.marketry.domain.auth.dto.AdminPageMetricResponse;
import kr.co.marketry.domain.auth.dto.AdminVisitorDeviceResponse;
import kr.co.marketry.domain.auth.dto.AdminVisitorHourResponse;
import kr.co.marketry.domain.auth.dto.AdminVisitorSourceResponse;
import kr.co.marketry.domain.auth.dto.ClientMetricEventRequest;
import kr.co.marketry.domain.auth.enums.VisitorDevice;
import kr.co.marketry.domain.auth.enums.VisitorSource;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** 방문·접속·로그인 집계 SQL. 시험끼리 섞이지 않게 저마다 다른 달을 쓴다. */
class VisitMetricDatabaseTest extends DatabaseTest {

    @Autowired
    private VisitorDailyRepository visitorDailyRepository;

    @Autowired
    private UserAccessDailyRepository userAccessDailyRepository;

    @Autowired
    private LoginFunnelRepository loginFunnelRepository;

    @Autowired
    private AdminDashboardMetricRepository adminDashboardMetricRepository;

    @Test
    void 비회원_방문은_하루에_한_번만_처음_값으로_센다() {
        LocalDate day = LocalDate.of(2030, 1, 7);

        visitorDailyRepository.recordVisit(day, 9, "visitor-1", VisitorSource.NAVER, VisitorDevice.PC);
        visitorDailyRepository.recordVisit(day, 15, "visitor-1", VisitorSource.GOOGLE, VisitorDevice.MOBILE);
        visitorDailyRepository.recordVisit(day, 9, "visitor-2", VisitorSource.NAVER, null);

        assertThat(visitorDailyRepository.countVisitorsByDate(day, day))
                .containsExactly(new AdminDailyAccessResponse(day, 2));
        assertThat(visitorDailyRepository.countVisitorsBySource(day, day))
                .containsExactly(new AdminVisitorSourceResponse(VisitorSource.NAVER, 2));
        assertThat(visitorDailyRepository.countVisitorsByDevice(day, day))
                .containsExactly(new AdminVisitorDeviceResponse(VisitorDevice.PC, 1));
        assertThat(visitorDailyRepository.countVisitorsByHour(day, day))
                .containsExactly(new AdminVisitorHourResponse(9, 2));
    }

    @Test
    void 봇_방문은_이름별로_쌓이고_화면_없는_브라우저를_따로_센다() {
        LocalDate day = LocalDate.of(2030, 2, 4);

        visitorDailyRepository.recordBotVisit(day, "googlebot");
        visitorDailyRepository.recordBotVisit(day, "googlebot");
        visitorDailyRepository.recordBotVisit(day, "headless");

        assertThat(visitorDailyRepository.countBotVisitsByName(day, day))
                .containsExactly(
                        new AdminBotNameCountResponse("googlebot", 2), new AdminBotNameCountResponse("headless", 1));
        assertThat(visitorDailyRepository.countBotVisitsByDate(day, day))
                .containsExactly(new AdminBotDayCountResponse(day, 3, 1));
        assertThat(visitorDailyRepository.countBotVisitsByDateAndName(day, day)).hasSize(2);
    }

    @Test
    void 회원_접속은_날마다_한_줄이고_관리자는_집계에서_빠진다() {
        LocalDate day = LocalDate.of(2030, 3, 4);
        Long member = createUser();
        Long admin = createUser();
        jdbcTemplate.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", admin);

        userAccessDailyRepository.recordAccess(member, day.atTime(9, 0));
        userAccessDailyRepository.recordAccess(member, day.atTime(10, 0));
        userAccessDailyRepository.recordAccess(member, day.plusDays(1).atTime(9, 0));
        userAccessDailyRepository.recordAccess(admin, day.atTime(9, 0));

        assertThat(userAccessDailyRepository.countMembersByDate(day, day))
                .containsExactly(new AdminDailyAccessResponse(day, 1));
        assertThat(userAccessDailyRepository.countAccessDaysByUser(List.of(member), day, day.plusDays(1)))
                .isEqualTo(Map.of(member, 2L));
        assertThat(userAccessDailyRepository.countAccessDaysPerMember(day, day.plusDays(1)))
                .containsExactly(2L);
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT last_access_at FROM user_access_daily WHERE user_id = ? AND access_date = ?",
                        LocalDateTime.class,
                        member,
                        day))
                .isEqualTo(day.atTime(10, 0));
    }

    @Test
    void 로그인_단계는_쌓아_세고_오래된_기록은_지운다() {
        // 지우기는 그 날짜보다 앞선 모든 기록에 걸리므로 다른 시험보다 앞선 해를 쓴다.
        LocalDate day = LocalDate.of(2020, 4, 1);

        loginFunnelRepository.record(day, "START", "google");
        loginFunnelRepository.record(day, "START", "google");
        assertThat(loginFunnelRepository.sumByStepAndProvider(day, day))
                .containsExactly(new LoginFunnelRepository.Row("START", "google", 2));

        loginFunnelRepository.purgeBefore(day.plusDays(1));

        assertThat(loginFunnelRepository.sumByStepAndProvider(day, day)).isEmpty();
    }

    @Test
    void 관리자_요약은_화면별_평균과_일주일_안_분류와_재방문을_센다() {
        LocalDate today = LocalDate.of(2030, 6, 20);
        // 가입한 지 8일이 지난 회원만 센다.
        LocalDateTime joinedAt = today.minusDays(8).atTime(10, 0);
        Long active = createUserJoinedAt(joinedAt);
        createUserJoinedAt(joinedAt);
        jdbcTemplate.update(
                "UPDATE users SET first_mine_classification_at = ? WHERE id = ?", joinedAt.plusDays(1), active);
        userAccessDailyRepository.recordAccess(active, joinedAt.plusDays(2));
        adminDashboardMetricRepository.record(today, new ClientMetricEventRequest("SUMMARY", "PAGE_LOAD", 100L));
        adminDashboardMetricRepository.record(today, new ClientMetricEventRequest("HOME", "PAGE_LOAD", 300L));
        adminDashboardMetricRepository.record(today, new ClientMetricEventRequest("MAP", "CLIENT_ERROR", null));
        adminDashboardMetricRepository.record(today, new ClientMetricEventRequest("MAP", "PC_CAPTURE", 50L));

        AdminDashboardMetricResponse summary = adminDashboardMetricRepository.summarize(today, 7);

        assertThat(summary.classificationEligibleMembers()).isEqualTo(2);
        assertThat(summary.classifiedMembers()).isEqualTo(1);
        assertThat(summary.revisitEligibleMembers()).isEqualTo(2);
        assertThat(summary.returningMembers()).isEqualTo(1);
        assertThat(summary.pages())
                .containsExactly(
                        new AdminPageMetricResponse("MAP", 0, 0, 1), new AdminPageMetricResponse("SUMMARY", 2, 200, 0));
        assertThat(summary.pcCaptures()).isEqualTo(1);
        assertThat(summary.averagePcCaptureMs()).isEqualTo(50);
        assertThat(summary.mobileCaptures()).isZero();
    }

    private Long createUserJoinedAt(LocalDateTime joinedAt) {
        Long user = createUser();
        jdbcTemplate.update("UPDATE users SET created_at = ? WHERE id = ?", joinedAt, user);
        return user;
    }
}
