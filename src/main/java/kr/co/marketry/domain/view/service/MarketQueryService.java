package kr.co.marketry.domain.view.service;

import java.time.LocalDateTime;
import java.util.Comparator;
import kr.co.marketry.domain.stock.entity.MarketOverviewSnapshot;
import kr.co.marketry.domain.stock.repository.MarketOverviewSnapshotRepository;
import kr.co.marketry.domain.view.dto.MarketOverviewItem;
import kr.co.marketry.domain.view.dto.MarketSummaryResponse;
import kr.co.marketry.domain.view.dto.SnapshotResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class MarketQueryService {

    private final MarketOverviewSnapshotRepository marketOverviewSnapshotRepository;

    /** 한국 지수 막대와 CALENDAR가 쓰는 최신 지수·등락 종목 수를 반환한다. */
    public MarketSummaryResponse getMarketSummary() {
        return new MarketSummaryResponse(getMarketOverviews());
    }

    private SnapshotResponse<MarketOverviewItem> getMarketOverviews() {
        LocalDateTime latestSnapshotTime = marketOverviewSnapshotRepository
                .findFirstByOrderBySnapshotTimeDesc()
                .map(MarketOverviewSnapshot::getSnapshotTime)
                .orElse(null);
        if (latestSnapshotTime == null) {
            return SnapshotResponse.empty();
        }

        // marketType은 @Enumerated(STRING)이라 DB ORDER BY는 문자열 순(KOSDAQ < KOSPI)이 됨 -
        // enum 선언 순서(KOSPI, KOSDAQ)대로 나오도록 Java에서 재정렬.
        var snapshots = marketOverviewSnapshotRepository.findBySnapshotTime(latestSnapshotTime).stream()
                .sorted(Comparator.comparing(MarketOverviewSnapshot::getMarketType))
                .toList();

        return new SnapshotResponse<>(
                latestSnapshotTime,
                snapshots.stream().map(MarketOverviewItem::from).toList());
    }
}
