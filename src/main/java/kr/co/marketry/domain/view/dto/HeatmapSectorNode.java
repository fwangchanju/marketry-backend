package kr.co.marketry.domain.view.dto;

import java.math.BigDecimal;
import java.util.List;

public record HeatmapSectorNode(
        Long sectorId,
        String sectorName,
        boolean isExcluded,
        BigDecimal totalMarketValue,
        List<HeatmapSectorNode> children,
        List<HeatmapItem> items,
        String stableKey) {

    public HeatmapSectorNode(
            Long sectorId,
            String sectorName,
            boolean isExcluded,
            BigDecimal totalMarketValue,
            List<HeatmapSectorNode> children,
            List<HeatmapItem> items) {
        this(sectorId, sectorName, isExcluded, totalMarketValue, children, items, null);
    }

    // 거래소 히트맵 노드용 — exclude 대상 아님, 변화율 미계산, 자식 없음(1뎁스).
    public static HeatmapSectorNode leaf(
            Long sectorId, String sectorName, BigDecimal totalMarketValue, List<HeatmapItem> items) {
        return new HeatmapSectorNode(sectorId, sectorName, false, totalMarketValue, List.of(), items, null);
    }
}
