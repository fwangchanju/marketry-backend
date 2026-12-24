package kr.co.marketry.domain.mine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.mine.dto.ClassificationUploadRequest;
import kr.co.marketry.domain.mine.entity.MineSector;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineSectorRepository;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class MineStockSectorDatabaseTest extends DatabaseTest {

    private static final ClassificationMarket KOREA = ClassificationMarket.KOREA;

    @Autowired
    private MineStockSectorService mineStockSectorService;

    @Autowired
    private MineSectorRepository mineSectorRepository;

    private Long userA;
    private Long userB;
    private Long sectorA;
    private Long sectorB;
    private String stock;

    @BeforeEach
    void setUp() {
        userA = createUser();
        userB = createUser();
        sectorA = createSector(userA, "반도체");
        sectorB = createSector(userB, "반도체");
        stock = createKoreanStock();
    }

    @Test
    void 같은_종목을_다시_배정하면_줄이_늘지_않고_그룹만_바뀐다() {
        Long other = createSector(userA, "은행");
        loginAs(userA);

        mineStockSectorService.assign(KOREA, stock, sectorA);
        mineStockSectorService.assign(KOREA, stock, other);

        assertThat(mineStockSectorService.getAssignments(KOREA)).containsOnly(Map.entry(stock, other));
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
        mineStockSectorService.bulkAssign(KOREA, List.of(stock, second), sectorA);
        mineStockSectorService.updateAlias(stock, "가");
        loginAs(userB);
        mineStockSectorService.assign(KOREA, stock, sectorB);
        mineStockSectorService.updateAlias(stock, "나");

        mineStockSectorService.bulkUnassign(KOREA, List.of(stock, second));
        mineStockSectorService.updateAlias(stock, "");

        assertThat(mineStockSectorService.getAssignments(KOREA)).isEmpty();
        loginAs(userA);
        assertThat(mineStockSectorService.getAssignments(KOREA)).containsOnlyKeys(stock, second);
        assertThat(aliasOf(userA)).containsExactly("가");
        assertThat(aliasOf(userB)).isEmpty();
    }

    @Test
    void 약칭을_다시_저장하면_새_값으로_바뀐다() {
        loginAs(userA);

        mineStockSectorService.updateAlias(stock, "처음");
        mineStockSectorService.updateAlias(stock, "나중");

        assertThat(aliasOf(userA)).containsExactly("나중");
    }

    @Test
    void 다른_회원의_그룹에는_종목을_넣을_수_없다() {
        loginAs(userA);

        assertThatThrownBy(() -> mineStockSectorService.assign(KOREA, stock, sectorB))
                .isInstanceOf(NotFoundException.class);
        // 서비스가 놓치더라도 DB가 막는다.
        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO mine_stock_sector (user_id, market, stock_code, sector_id, created_at, updated_at)"
                                + " VALUES (?, 'KOREA', ?, ?, now(), now())",
                        userA,
                        stock,
                        sectorB))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_mine_stock_sector_sector_user");
    }

    @Test
    void 같은_번호의_일본과_대만_종목은_따로_저장된다() {
        Long japan = createSector(userA, ClassificationMarket.JAPAN, "일본 그룹");
        Long taiwan = createSector(userA, ClassificationMarket.TAIWAN, "대만 그룹");
        loginAs(userA);

        mineStockSectorService.assign(ClassificationMarket.JAPAN, "1605", japan);
        mineStockSectorService.assign(ClassificationMarket.TAIWAN, "1605", taiwan);

        assertThat(mineStockSectorService.getAssignments(ClassificationMarket.JAPAN))
                .containsOnly(Map.entry("1605", japan));
        assertThat(mineStockSectorService.getAssignments(ClassificationMarket.TAIWAN))
                .containsOnly(Map.entry("1605", taiwan));
    }

    @Test
    void 분류를_올리면_없던_그룹을_단계대로_만들고_종목을_넣는다() {
        loginAs(userA);

        var response = mineStockSectorService.uploadClassification(
                KOREA,
                new ClassificationUploadRequest(List.of(
                        new ClassificationUploadRequest.Assignment(List.of("금융", "보험", "손해보험"), List.of(stock)))));

        assertThat(response.createdSectorCount()).isEqualTo(3);
        assertThat(response.failedStockCodes()).isEmpty();
        Long sectorId = mineStockSectorService.getAssignments(KOREA).get(stock);
        assertThat(mineSectorRepository.findById(sectorId))
                .get()
                .extracting(MineSector::getName, MineSector::getDepth)
                .containsExactly("손해보험", 2);
    }

    private Long createSector(Long userId, String name) {
        return createSector(userId, KOREA, name);
    }

    private Long createSector(Long userId, ClassificationMarket market, String name) {
        return mineSectorRepository
                .save(MineSector.createParent(userId, market, name))
                .getId();
    }

    private List<String> aliasOf(Long userId) {
        return jdbcTemplate.queryForList(
                "SELECT alias FROM mine_stock_alias WHERE user_id = ? AND stock_code = ?", String.class, userId, stock);
    }
}
