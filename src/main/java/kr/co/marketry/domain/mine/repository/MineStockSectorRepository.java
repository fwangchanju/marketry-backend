package kr.co.marketry.domain.mine.repository;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import kr.co.marketry.domain.mine.entity.MineStockSector;
import kr.co.marketry.domain.mine.entity.MineStockSectorId;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface MineStockSectorRepository
        extends JpaRepository<MineStockSector, MineStockSectorId>, MineStockSectorRepositoryCustom {

    List<MineStockSector> findAllByIdUserIdAndMarket(Long userId, ClassificationMarket market);

    List<MineStockSector> findByIdUserIdAndSectorId(Long userId, Long sectorId);

    List<MineStockSector> findAllByMarket(ClassificationMarket market);

    long deleteByIdUserIdAndMarketAndIdStockCodeIn(
            Long userId, ClassificationMarket market, Collection<String> stockCodes);

    /** 업종에 담긴 배정 행을 FOR UPDATE로 잠근다 — 삭제하려고 센 종목 수와 옮길 종목이 같은 상태에서 움직이게 한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<MineStockSector> findLockedByIdUserIdAndSectorId(Long userId, Long sectorId);
}
