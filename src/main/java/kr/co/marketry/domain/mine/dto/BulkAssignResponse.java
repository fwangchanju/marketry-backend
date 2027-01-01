package kr.co.marketry.domain.mine.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** failedStockCodes가 비어있으면 전부 반영된 것, 값이 있으면 그 종목들만 반영되지 않은 것. */
public record BulkAssignResponse(List<String> failedStockCodes, Long groupId) {
    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("sectorId")
    public Long legacySectorId() {
        return groupId;
    }
}
