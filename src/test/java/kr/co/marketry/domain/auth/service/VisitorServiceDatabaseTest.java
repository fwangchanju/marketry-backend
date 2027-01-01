package kr.co.marketry.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.auth.repository.VisitorDailyRepository;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class VisitorServiceDatabaseTest extends DatabaseTest {

    @Autowired
    private VisitorService visitorService;

    @Autowired
    private VisitorDailyRepository visitorDailyRepository;

    @Test
    void 보관_기간이_지난_로봇_방문만_지운다() {
        // given
        String botName = "cleanup-test";
        LocalDate today = LocalDate.now(Zone.KST.zoneId());
        visitorDailyRepository.recordBotVisit(today.minusDays(200), botName);
        visitorDailyRepository.recordBotVisit(today.minusDays(100), botName);

        // when
        visitorService.purgeOlderThan(180);

        // then
        assertThat(jdbcTemplate.queryForList(
                        "SELECT visit_date FROM bot_visit_daily WHERE bot_name = ?", LocalDate.class, botName))
                .containsExactly(today.minusDays(100));
    }
}
