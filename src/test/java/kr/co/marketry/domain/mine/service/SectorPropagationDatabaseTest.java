package kr.co.marketry.domain.mine.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import kr.co.marketry.common.event.IndustryInfoCreatedEvent;
import kr.co.marketry.common.event.StockInfoSyncedEvent;
import kr.co.marketry.common.event.StockSuspensionSyncedEvent;
import kr.co.marketry.common.event.UserSignedUpEvent;
import kr.co.marketry.domain.mine.entity.MineSector;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineSectorRepository;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

/** 가입·종목 수집·거래 정지·지수 편입 때 서버가 회원 분류를 한꺼번에 고치는 SQL을 확인한다. */
class SectorPropagationDatabaseTest extends DatabaseTest {

    private static final long PUBLISHED_USER = 900_000L;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private NewInclusionAssignmentService newInclusionAssignmentService;

    @Autowired
    private MineSectorRepository mineSectorRepository;

    @Autowired
    private MineStockSectorService mineStockSectorService;

    @Test
    void 가입하면_보호_그룹과_빈_설정이_생긴다() {
        Long user = createUser();

        eventPublisher.publishEvent(new UserSignedUpEvent(user));

        assertThat(mineSectorRepository.findAllByUserIdAndMarket(user, ClassificationMarket.KOREA))
                .extracting(MineSector::getName)
                .containsExactlyInAnyOrder("미분류", "신규 상장", "거래 정지");
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT payload::text FROM user_preference WHERE user_id = ?", String.class, user))
                .isEqualTo("{}");
    }

    @Test
    void 새_업종은_모든_회원에게_한_번만_생긴다() {
        Long first = createUser();
        Long second = createUser();

        eventPublisher.publishEvent(new IndustryInfoCreatedEvent("시험 업종"));
        eventPublisher.publishEvent(new IndustryInfoCreatedEvent("시험 업종"));

        assertThat(jdbcTemplate.queryForList(
                        "SELECT user_id FROM mine_sector WHERE name = '시험 업종' AND user_id IN (?, ?)",
                        Long.class,
                        first,
                        second))
                .containsExactlyInAnyOrder(first, second);
    }

    @Test
    void 새로_상장한_종목은_신규_상장에_들어가고_이미_분류한_회원은_그대로다() {
        Long newcomer = createUser();
        Long classified = createUser();
        String stock = createKoreanStock();
        assign(classified, ClassificationMarket.KOREA, "직접 만든 그룹", stock);

        eventPublisher.publishEvent(new StockInfoSyncedEvent(List.of(stock)));

        assertThat(sectorNameOf(newcomer, stock)).containsExactly("신규 상장");
        assertThat(sectorNameOf(classified, stock)).containsExactly("직접 만든 그룹");
    }

    @Test
    void 거래_정지_종목은_거래_정지로_갔다가_재개되면_미분류로_간다() {
        Long user = createUser();
        String stock = createKoreanStock();
        assign(user, ClassificationMarket.KOREA, "직접 만든 그룹", stock);

        eventPublisher.publishEvent(new StockSuspensionSyncedEvent(Set.of(stock), Set.of()));

        assertThat(sectorNameOf(user, stock)).containsExactly("거래 정지");
        assertThat(sectorNameOf(PUBLISHED_USER, stock)).isEmpty();

        eventPublisher.publishEvent(new StockSuspensionSyncedEvent(Set.of(), Set.of(stock)));

        assertThat(sectorNameOf(user, stock)).containsExactly("미분류");
    }

    @Test
    void 지수에_새로_들어온_종목은_그_시장을_쓰는_회원에게만_들어간다() {
        Long japanUser = createUser();
        Long otherUser = createUser();
        assign(japanUser, ClassificationMarket.JAPAN, "자동차", "7203");
        newInclusionAssignmentService.assignForAllUsers();
        jdbcTemplate.update("DELETE FROM overseas_constituent WHERE market = 'JAPAN' AND stock_code = '6758'");

        newInclusionAssignmentService.assignForAllUsers();

        assertThat(sectorNameOf(japanUser, "6758")).containsExactly("신규 편입");
        assertThat(sectorNameOf(japanUser, "7203")).containsExactly("자동차");
        assertThat(sectorNameOf(otherUser, "6758")).isEmpty();
    }

    private void assign(Long userId, ClassificationMarket market, String sectorName, String stock) {
        Long sectorId = mineSectorRepository
                .save(MineSector.createParent(userId, market, sectorName))
                .getId();
        loginAs(userId);
        mineStockSectorService.assign(market, stock, sectorId);
    }

    private List<String> sectorNameOf(Long userId, String stockCode) {
        return jdbcTemplate.queryForList("""
                SELECT sector.name FROM mine_stock_sector assignment
                JOIN mine_sector sector ON sector.id = assignment.sector_id
                WHERE assignment.user_id = ? AND assignment.stock_code = ?
                """, String.class, userId, stockCode);
    }
}
