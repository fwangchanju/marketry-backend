package kr.co.marketry.domain.view.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** 지도의 그룹({@link HeatmapGroupNode})과 같은 모양이고, 종목에 날짜별 값이 들어 있다. */
public record MonthCloseGroup(
        Long groupId,
        String groupName,
        boolean isExcluded,
        String stableKey,
        List<MonthCloseGroup> children,
        List<MonthCloseStock> stocks) {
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
