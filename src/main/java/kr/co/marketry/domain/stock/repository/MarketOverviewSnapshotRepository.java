package kr.co.marketry.domain.stock.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.stock.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MarketOverviewSnapshotRepository extends JpaRepository<MarketOverviewSnapshot, Long> {

    boolean existsByMarketTypeAndSnapshotTime(Market market, LocalDateTime snapshotTime);

    @Modifying
    @Query(
            "DELETE FROM MarketOverviewSnapshot snapshot WHERE snapshot.marketType = :market AND snapshot.snapshotTime = :snapshotTime")
    int deleteByMarketAndSnapshotTime(
            @Param("market") Market market, @Param("snapshotTime") LocalDateTime snapshotTime);

    Optional<MarketOverviewSnapshot> findFirstByOrderBySnapshotTimeDesc();

    List<MarketOverviewSnapshot> findBySnapshotTime(LocalDateTime snapshotTime);

    List<MarketOverviewSnapshot> findBySnapshotTimeInOrderBySnapshotTimeAscMarketTypeAsc(
            Collection<LocalDateTime> snapshotTimes);

    List<MarketOverviewSnapshot> findBySnapshotTimeGreaterThanEqualAndSnapshotTimeLessThanOrderBySnapshotTimeAsc(
            LocalDateTime from, LocalDateTime to);
}
