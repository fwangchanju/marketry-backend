package kr.co.marketry.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.auth.entity.UserAccount;
import kr.co.marketry.domain.auth.repository.UserAccessDailyRepository;
import kr.co.marketry.domain.mine.entity.MineSector;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineSectorRepository;
import kr.co.marketry.domain.mine.service.MineSnapshotService;
import kr.co.marketry.domain.mine.service.MineStockSectorService;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class AccountWithdrawalDatabaseTest extends DatabaseTest {

    private static final ClassificationMarket KOREA = ClassificationMarket.KOREA;

    @Autowired
    private AuthService authService;

    @Autowired
    private AccountWithdrawalService accountWithdrawalService;

    @Autowired
    private UserAccessDailyRepository userAccessDailyRepository;

    @Autowired
    private MineSectorRepository mineSectorRepository;

    @Autowired
    private MineStockSectorService mineStockSectorService;

    @Autowired
    private MineSnapshotService mineSnapshotService;

    @Test
    void 탈퇴하면_회원_번호가_남은_표가_없고_다른_회원은_그대로다() {
        // 가입 초기화와 로그인 기록까지 실제 코드로 만든다.
        authService.signupForDevelopment();
        Long leaving = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE issuer = ?", Long.class, UserAccount.LOCAL_TEST_ISSUER);
        Long staying = createUser();
        String stock = createKoreanStock();
        classify(leaving, stock);
        classify(staying, stock);

        accountWithdrawalService.withdraw(leaving);

        assertThat(tablesHolding(leaving)).isEmpty();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users WHERE id = ?", Long.class, leaving))
                .isZero();
        assertThat(tablesHolding(staying))
                .contains("mine_sector", "mine_stock_sector", "mine_stock_alias", "mine_snapshot", "user_access_daily");
    }

    private void classify(Long userId, String stock) {
        MineSector parent = mineSectorRepository.save(MineSector.createParent(userId, KOREA, "금융"));
        MineSector child = mineSectorRepository.save(MineSector.createChild(userId, "은행", parent));
        loginAs(userId);
        mineStockSectorService.assign(KOREA, stock, child.getId());
        mineStockSectorService.updateAlias(stock, "약칭");
        mineSnapshotService.save(KOREA, "버전");
        userAccessDailyRepository.recordAccess(userId, LocalDateTime.of(2026, 1, 5, 9, 0));
    }

    /** 회원 번호 칸이 있는 표를 DB에서 직접 찾으므로, 새 표를 만들고 탈퇴 처리에서 빠뜨려도 걸린다. */
    private List<String> tablesHolding(Long userId) {
        return jdbcTemplate.queryForList("""
                        SELECT columns.table_name FROM information_schema.columns columns
                        JOIN information_schema.tables tables USING (table_schema, table_name)
                        WHERE columns.table_schema = 'public' AND columns.column_name = 'user_id'
                          AND tables.table_type = 'BASE TABLE'
                        """, String.class).stream()
                .filter(table -> jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM " + table + " WHERE user_id = ?", Long.class, userId)
                        > 0)
                .toList();
    }
}
