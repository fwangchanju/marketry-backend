package kr.co.marketry.domain.mine.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record ClassificationUploadResponse(
        int createdGroupCount, List<AppliedAssignment> appliedAssignments, List<String> failedStockCodes) {

    public record AppliedAssignment(List<String> path, Long groupId, List<String> stockCodes) {
        @JsonProperty("sectorId")
        public Long legacySectorId() {
            return groupId;
        }
    }

    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("createdSectorCount")
    public int legacyCreatedSectorCount() {
        return createdGroupCount;
    }
}
