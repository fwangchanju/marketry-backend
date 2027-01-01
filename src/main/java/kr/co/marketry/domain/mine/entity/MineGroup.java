package kr.co.marketry.domain.mine.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.ProtectedGroup;
import lombok.Getter;

// 표와 칸 이름은 회원 분류가 담긴 운영 DB의 옛 이름(sector)을 그대로 쓴다.
@Table(name = "mine_sector")
@Entity
@Getter
public class MineGroup {

    /** 신규 종목이 자동 배정되는 최상위 업종 이름 — 삭제할 수 없다. */
    public static final String NEW_LISTING_NAME = ProtectedGroup.NEW_LISTING.getGroupName();

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "parent_id")
    private Long parentId;

    @Column(name = "snapshot_id")
    private Long snapshotId;

    @Column(name = "stable_key", nullable = false, updatable = false)
    private UUID stableKey;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 16)
    private ClassificationMarket market;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false)
    private int depth;

    @Column(name = "is_excluded", nullable = false)
    private boolean isExcluded;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    protected MineGroup() {}

    /** 삭제·이름 변경·이동이 불가능한 보호 업종(신규 상장·거래 정지·미분류)인지 — 최상위에 있는 같은 이름의 업종만 해당한다. */
    public boolean isProtected() {
        return parentId == null && market.isProtectedName(name);
    }

    /** 거래 정지 종목이 자동 배정되는 "거래 정지" 업종인지 — 사용자가 직접 종목을 넣을 수 없다. */
    public boolean isSuspended() {
        return parentId == null
                && market.locksSuspendedStocks()
                && ProtectedGroup.SUSPENDED.getGroupName().equals(name);
    }

    public static MineGroup createParent(Long userId, ClassificationMarket market, String name) {
        return createParent(userId, market, name, UUID.randomUUID());
    }

    public static MineGroup createParent(Long userId, ClassificationMarket market, String name, UUID stableKey) {
        var entity = new MineGroup();
        entity.userId = userId;
        entity.name = name;
        entity.stableKey = stableKey == null ? UUID.randomUUID() : stableKey;
        entity.market = market;
        entity.parentId = null;
        entity.depth = 0;
        entity.isExcluded = false;
        LocalDateTime now = LocalDateTime.now(Zone.KST.zoneId());
        entity.createdAt = now;
        entity.updatedAt = now;
        return entity;
    }

    public static MineGroup createChild(Long userId, String name, MineGroup parent) {
        return createChild(userId, name, parent, UUID.randomUUID());
    }

    public static MineGroup createChild(Long userId, String name, MineGroup parent, UUID stableKey) {
        var entity = new MineGroup();
        entity.userId = userId;
        entity.name = name;
        entity.stableKey = stableKey == null ? UUID.randomUUID() : stableKey;
        entity.market = parent.market;
        entity.parentId = parent.id;
        entity.depth = parent.depth + 1;
        entity.isExcluded = false;
        LocalDateTime now = LocalDateTime.now(Zone.KST.zoneId());
        entity.createdAt = now;
        entity.updatedAt = now;
        return entity;
    }

    public void tagSnapshot(Long snapshotId) {
        this.snapshotId = snapshotId;
        this.updatedAt = LocalDateTime.now(Zone.KST.zoneId());
    }

    public void rename(String name) {
        this.name = name;
        this.updatedAt = LocalDateTime.now(Zone.KST.zoneId());
    }

    public void changeParent(Long parentId) {
        this.parentId = parentId;
        this.updatedAt = LocalDateTime.now(Zone.KST.zoneId());
    }

    public void changeDepth(int depth) {
        this.depth = depth;
        this.updatedAt = LocalDateTime.now(Zone.KST.zoneId());
    }

    public void exclude() {
        this.isExcluded = true;
        this.updatedAt = LocalDateTime.now(Zone.KST.zoneId());
    }

    public void include() {
        this.isExcluded = false;
        this.updatedAt = LocalDateTime.now(Zone.KST.zoneId());
    }

    public boolean hasNoParent() {
        return parentId == null;
    }
}
