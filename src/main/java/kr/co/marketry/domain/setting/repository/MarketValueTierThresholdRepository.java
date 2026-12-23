package kr.co.marketry.domain.setting.repository;

import java.util.List;
import kr.co.marketry.domain.setting.entity.MarketValueTierThreshold;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MarketValueTierThresholdRepository extends JpaRepository<MarketValueTierThreshold, Long> {

    List<MarketValueTierThreshold> findAllByUserIdOrderByThresholdValueAsc(Long userId);

    void deleteAllByUserId(Long userId);
}
