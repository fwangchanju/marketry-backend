package kr.co.marketry.domain.view.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * 한국 CALENDAR·TREND의 한 달. 날짜마다 지도를 통째로 받으면 분류와 종목 이름이 날마다 되풀이돼 무거워서, 분류는 한 번만 담고 종목마다 날짜별 값만
 * 줄지어 담는다. 종목 값의 순서는 days와 같다.
 */
public record MonthCloses(List<HeatmapSnapshotDay> days, List<MonthCloseGroup> groups) {
    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("sectors")
    public List<MonthCloseGroup> legacySectors() {
        return groups;
    }
}
