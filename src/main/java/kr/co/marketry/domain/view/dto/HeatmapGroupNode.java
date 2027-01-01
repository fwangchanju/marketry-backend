package kr.co.marketry.domain.view.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.List;

public record HeatmapGroupNode(
        Long groupId,
        String groupName,
        boolean isExcluded,
        BigDecimal totalMarketValue,
        List<HeatmapGroupNode> children,
        List<HeatmapItem> items,
        String stableKey) {

    public HeatmapGroupNode(
            Long groupId,
            String groupName,
            boolean isExcluded,
            BigDecimal totalMarketValue,
            List<HeatmapGroupNode> children,
            List<HeatmapItem> items) {
        this(groupId, groupName, isExcluded, totalMarketValue, children, items, null);
    }

    // 거래소 히트맵 노드용 — exclude 대상 아님, 변화율 미계산, 자식 없음(1뎁스).
    public static HeatmapGroupNode leaf(
            Long groupId, String groupName, BigDecimal totalMarketValue, List<HeatmapItem> items) {
        return new HeatmapGroupNode(groupId, groupName, false, totalMarketValue, List.of(), items, null);
    }

    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("sectorId")
    public Long legacySectorId() {
        return groupId;
    }

    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("sectorName")
    public String legacySectorName() {
        return groupName;
    }
}
