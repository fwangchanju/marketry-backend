package kr.co.marketry.domain.mine.repository;

import java.util.List;
import kr.co.marketry.domain.mine.entity.MineSnapshot;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MineSnapshotRepository extends JpaRepository<MineSnapshot, Long> {

    List<MineSnapshot> findAllByUserIdAndMarketOrderByCreatedAtDesc(Long userId, ClassificationMarket market);

    java.util.Optional<MineSnapshot> findByIdAndUserIdAndMarket(Long id, Long userId, ClassificationMarket market);

    void deleteByIdAndUserIdAndMarket(Long id, Long userId, ClassificationMarket market);

    /** 회원 탈퇴 — 한 회원의 모든 시장 스냅샷을 지운다. 업종이 스냅샷을 가리키므로 업종을 먼저 지운 뒤에 부른다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from MineSnapshot e where e.userId = :userId")
    void deleteAllOfWithdrawnUser(@Param("userId") Long userId);
}
