package kr.co.marketry.domain.mine.repository;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import kr.co.marketry.domain.mine.entity.MineStockGroup;
import kr.co.marketry.domain.mine.entity.MineStockGroupId;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface MineStockGroupRepository
        extends JpaRepository<MineStockGroup, MineStockGroupId>, MineStockGroupRepositoryCustom {

    List<MineStockGroup> findAllByIdUserIdAndMarket(Long userId, ClassificationMarket market);

    List<MineStockGroup> findByIdUserIdAndGroupId(Long userId, Long groupId);

    List<MineStockGroup> findAllByMarket(ClassificationMarket market);

    long deleteByIdUserIdAndMarketAndIdStockCodeIn(
            Long userId, ClassificationMarket market, Collection<String> stockCodes);

    /** 업종에 담긴 배정 행을 FOR UPDATE로 잠근다 — 삭제하려고 센 종목 수와 옮길 종목이 같은 상태에서 움직이게 한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<MineStockGroup> findLockedByIdUserIdAndGroupId(Long userId, Long groupId);
}
