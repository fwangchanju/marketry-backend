package kr.co.marketry.domain.stock.repository;

import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.stock.entity.SectorPriceSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SectorPriceSnapshotRepository
        extends JpaRepository<SectorPriceSnapshot, Long>, SectorPriceSnapshotRepositoryCustom {

    boolean existsByMarketTypeAndSnapshotTime(Market market, LocalDateTime snapshotTime);

    @Modifying
    @Query(
            "DELETE FROM SectorPriceSnapshot snapshot WHERE snapshot.marketType = :market AND snapshot.snapshotTime = :snapshotTime")
    int deleteByMarketAndSnapshotTime(
            @Param("market") Market market, @Param("snapshotTime") LocalDateTime snapshotTime);

    List<SectorPriceSnapshot> findByMarketTypeInAndSnapshotTime(List<Market> markets, LocalDateTime snapshotTime);

    // 종목 차트의 장중 임시 봉용 — 고유 키(시장·종목·거래소·시각) 순서라 시장 목록을 같이 넘겨야 색인을 탄다.
    List<SectorPriceSnapshot> findByMarketTypeInAndStockCodeAndSnapshotTimeAfterOrderBySnapshotTimeAsc(
            List<Market> markets, String stockCode, LocalDateTime snapshotTime);
}
