package kr.co.marketry.domain.mine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.mine.entity.MineGroup;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineGroupRepository;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class MineSnapshotDatabaseTest extends DatabaseTest {

    private static final ClassificationMarket KOREA = ClassificationMarket.KOREA;

    @Autowired
    private MineSnapshotService mineSnapshotService;

    @Autowired
    private MineStockGroupService mineStockGroupService;

    @Autowired
    private MineGroupRepository mineGroupRepository;

    private Long user;
    private MineGroup parent;
    private MineGroup child;
    private String stock;

    @BeforeEach
    void setUp() {
        user = createUser();
        parent = mineGroupRepository.save(MineGroup.createParent(user, KOREA, "금융"));
        child = mineGroupRepository.save(MineGroup.createChild(user, "은행", parent));
        stock = createKoreanStock();
        loginAs(user);
        mineStockGroupService.assign(KOREA, stock, child.getId());
        mineStockGroupService.updateAlias(stock, "저장할 때");
    }

    @Test
    void 저장한_버전으로_되돌리면_그룹_단계와_종목과_약칭이_돌아온다() {
        Long snapshotId = mineSnapshotService.save(KOREA, "처음").id();
        MineGroup added = mineGroupRepository.save(MineGroup.createParent(user, KOREA, "나중 그룹"));
        mineStockGroupService.assign(KOREA, stock, added.getId());
        mineStockGroupService.updateAlias(stock, "바꾼 뒤");

        mineSnapshotService.restore(KOREA, snapshotId);

        Map<String, MineGroup> groups = groupsByName(user);
        assertThat(groups).containsOnlyKeys("금융", "은행", "미분류", "신규 상장", "거래 정지");
        assertThat(groups.get("은행").getParentId()).isEqualTo(groups.get("금융").getId());
        assertThat(groups.get("은행").getStableKey()).isEqualTo(child.getStableKey());
        assertThat(mineStockGroupService.getAssignments(KOREA))
                .containsOnly(Map.entry(stock, groups.get("은행").getId()));
        assertThat(jdbcTemplate.queryForList(
                        "SELECT alias FROM mine_stock_alias WHERE user_id = ?", String.class, user))
                .containsExactly("저장할 때");
        assertThat(mineSnapshotService.currentVersion(KOREA).id()).isEqualTo(snapshotId);
    }

    @Test
    void 한국을_되돌려도_일본_분류는_그대로다() {
        MineGroup japan = mineGroupRepository.save(MineGroup.createParent(user, ClassificationMarket.JAPAN, "일본 그룹"));
        mineStockGroupService.assign(ClassificationMarket.JAPAN, "7203", japan.getId());
        Long snapshotId = mineSnapshotService.save(KOREA, "한국만").id();

        mineSnapshotService.restore(KOREA, snapshotId);

        assertThat(mineStockGroupService.getAssignments(ClassificationMarket.JAPAN))
                .containsOnly(Map.entry("7203", japan.getId()));
    }

    @Test
    void 되돌려도_다른_회원의_분류와_약칭은_그대로다() {
        Long snapshotId = mineSnapshotService.save(KOREA, "내 버전").id();
        Long other = createUser();
        MineGroup otherGroup = mineGroupRepository.save(MineGroup.createParent(other, KOREA, "금융"));
        loginAs(other);
        mineStockGroupService.assign(KOREA, stock, otherGroup.getId());
        mineStockGroupService.updateAlias(stock, "남의 약칭");
        loginAs(user);

        mineSnapshotService.restore(KOREA, snapshotId);

        loginAs(other);
        assertThat(mineStockGroupService.getAssignments(KOREA)).containsOnly(Map.entry(stock, otherGroup.getId()));
        assertThat(jdbcTemplate.queryForList(
                        "SELECT alias FROM mine_stock_alias WHERE user_id = ?", String.class, other))
                .containsExactly("남의 약칭");
    }

    @Test
    void 다른_회원의_버전은_되돌리거나_지울_수_없다() {
        Long snapshotId = mineSnapshotService.save(KOREA, "내 버전").id();
        loginAs(createUser());

        assertThatThrownBy(() -> mineSnapshotService.restore(KOREA, snapshotId)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> mineSnapshotService.delete(KOREA, snapshotId)).isInstanceOf(NotFoundException.class);
        loginAs(user);
        assertThat(mineSnapshotService.getVersions(KOREA)).hasSize(1);
    }

    @Test
    void 쓰는_중인_버전을_지워도_그룹은_남는다() {
        Long snapshotId = mineSnapshotService.save(KOREA, "지울 버전").id();

        mineSnapshotService.delete(KOREA, snapshotId);

        assertThat(mineSnapshotService.getVersions(KOREA)).isEmpty();
        assertThat(groupsByName(user).values())
                .extracting(MineGroup::getSnapshotId)
                .containsOnlyNulls();
        assertThat(groupsByName(user)).containsKeys("금융", "은행");
    }

    private Map<String, MineGroup> groupsByName(Long userId) {
        List<MineGroup> groups = mineGroupRepository.findAllByUserIdAndMarket(userId, KOREA);
        return groups.stream().collect(Collectors.toMap(MineGroup::getName, group -> group));
    }
}
