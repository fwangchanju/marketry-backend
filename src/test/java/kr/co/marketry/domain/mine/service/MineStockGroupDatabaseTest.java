package kr.co.marketry.domain.mine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.mine.dto.ClassificationUploadRequest;
import kr.co.marketry.domain.mine.entity.MineGroup;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineGroupRepository;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class MineStockGroupDatabaseTest extends DatabaseTest {

    private static final ClassificationMarket KOREA = ClassificationMarket.KOREA;

    @Autowired
    private MineStockGroupService mineStockGroupService;

    @Autowired
    private MineGroupRepository mineGroupRepository;

    private Long userA;
    private Long userB;
    private Long groupA;
    private Long groupB;
    private String stock;

    @BeforeEach
    void setUp() {
        userA = createUser();
        userB = createUser();
        groupA = createGroup(userA, "반도체");
        groupB = createGroup(userB, "반도체");
        stock = createKoreanStock();
    }

    @Test
    void 같은_종목을_다시_배정하면_줄이_늘지_않고_그룹만_바뀐다() {
        Long other = createGroup(userA, "은행");
        loginAs(userA);

        mineStockGroupService.assign(KOREA, stock, groupA);
        mineStockGroupService.assign(KOREA, stock, other);

        assertThat(mineStockGroupService.getAssignments(KOREA)).containsOnly(Map.entry(stock, other));
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT first_mine_classification_at IS NOT NULL FROM users WHERE id = ?",
                        Boolean.class,
                        userA))
                .isTrue();
    }

    @Test
    void 두_회원이_같은_종목을_배정하고_빼도_서로_섞이지_않는다() {
        String second = createKoreanStock();
        loginAs(userA);
        mineStockGroupService.bulkAssign(KOREA, List.of(stock, second), groupA);
        mineStockGroupService.updateAlias(stock, "가");
        loginAs(userB);
        mineStockGroupService.assign(KOREA, stock, groupB);
        mineStockGroupService.updateAlias(stock, "나");

        mineStockGroupService.bulkUnassign(KOREA, List.of(stock, second));
        mineStockGroupService.updateAlias(stock, "");

        assertThat(mineStockGroupService.getAssignments(KOREA)).isEmpty();
        loginAs(userA);
        assertThat(mineStockGroupService.getAssignments(KOREA)).containsOnlyKeys(stock, second);
        assertThat(aliasOf(userA)).containsExactly("가");
        assertThat(aliasOf(userB)).isEmpty();
    }

    @Test
    void 약칭을_다시_저장하면_새_값으로_바뀐다() {
        loginAs(userA);

        mineStockGroupService.updateAlias(stock, "처음");
        mineStockGroupService.updateAlias(stock, "나중");

        assertThat(aliasOf(userA)).containsExactly("나중");
    }

    @Test
    void 다른_회원의_그룹에는_종목을_넣을_수_없다() {
        loginAs(userA);

        assertThatThrownBy(() -> mineStockGroupService.assign(KOREA, stock, groupB))
                .isInstanceOf(NotFoundException.class);
        // 서비스가 놓치더라도 DB가 막는다.
        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO mine_stock_sector (user_id, market, stock_code, sector_id, created_at, updated_at)"
                                + " VALUES (?, 'KOREA', ?, ?, now(), now())",
                        userA,
                        stock,
                        groupB))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_mine_stock_sector_sector_user");
    }

    @Test
    void 같은_번호의_일본과_대만_종목은_따로_저장된다() {
        Long japan = createGroup(userA, ClassificationMarket.JAPAN, "일본 그룹");
        Long taiwan = createGroup(userA, ClassificationMarket.TAIWAN, "대만 그룹");
        loginAs(userA);

        mineStockGroupService.assign(ClassificationMarket.JAPAN, "1605", japan);
        mineStockGroupService.assign(ClassificationMarket.TAIWAN, "1605", taiwan);

        assertThat(mineStockGroupService.getAssignments(ClassificationMarket.JAPAN))
                .containsOnly(Map.entry("1605", japan));
        assertThat(mineStockGroupService.getAssignments(ClassificationMarket.TAIWAN))
                .containsOnly(Map.entry("1605", taiwan));
    }

    @Test
    void 분류를_올리면_없던_그룹을_단계대로_만들고_종목을_넣는다() {
        loginAs(userA);

        var response = mineStockGroupService.uploadClassification(
                KOREA,
                new ClassificationUploadRequest(List.of(
                        new ClassificationUploadRequest.Assignment(List.of("금융", "보험", "손해보험"), List.of(stock)))));

        assertThat(response.createdGroupCount()).isEqualTo(3);
        assertThat(response.failedStockCodes()).isEmpty();
        Long groupId = mineStockGroupService.getAssignments(KOREA).get(stock);
        assertThat(mineGroupRepository.findById(groupId))
                .get()
                .extracting(MineGroup::getName, MineGroup::getDepth)
                .containsExactly("손해보험", 2);
    }

    private Long createGroup(Long userId, String name) {
        return createGroup(userId, KOREA, name);
    }

    private Long createGroup(Long userId, ClassificationMarket market, String name) {
        return mineGroupRepository
                .save(MineGroup.createParent(userId, market, name))
                .getId();
    }

    private List<String> aliasOf(Long userId) {
        return jdbcTemplate.queryForList(
                "SELECT alias FROM mine_stock_alias WHERE user_id = ? AND stock_code = ?", String.class, userId, stock);
    }
}
