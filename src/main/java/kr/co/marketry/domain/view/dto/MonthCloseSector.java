package kr.co.marketry.domain.view.dto;

import java.util.List;

/** 지도의 그룹({@link HeatmapSectorNode})과 같은 모양이고, 종목에 날짜별 값이 들어 있다. */
public record MonthCloseSector(
        Long sectorId,
        String sectorName,
        boolean isExcluded,
        String stableKey,
        List<MonthCloseSector> children,
        List<MonthCloseStock> stocks) {}
