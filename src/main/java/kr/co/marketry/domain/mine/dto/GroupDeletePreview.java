package kr.co.marketry.domain.mine.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import kr.co.marketry.domain.mine.enums.GroupDeleteBlockReason;

/**
 * 업종 삭제 미리보기. 삭제할 수 있으면 담긴 종목 전부가 내 기준 분류에서 빠지고(moveStockCount — 이름은 옛 동작 그대로 둔다), 삭제할 수 없으면 blockReason이 이유다.
 * blockingStocks·deletableGroups는 예전 응답과 호환하려고 남겨 두었고 항상 빈 목록이다.
 */
public record GroupDeletePreview(
        String groupName,
        boolean deletable,
        List<StockGroupItem> blockingStocks,
        List<String> deletableGroups,
        int moveStockCount,
        GroupDeleteBlockReason blockReason,
        List<String> subGroupNames) {

    public static GroupDeletePreview blocked(
            String groupName, GroupDeleteBlockReason reason, List<String> subGroupNames) {
        return new GroupDeletePreview(groupName, false, List.of(), List.of(), 0, reason, subGroupNames);
    }

    public static GroupDeletePreview deletable(String groupName, int moveStockCount) {
        return new GroupDeletePreview(groupName, true, List.of(), List.of(), moveStockCount, null, List.of());
    }

    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("sectorName")
    public String legacySectorName() {
        return groupName;
    }

    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("deletableSectors")
    public List<String> legacyDeletableSectors() {
        return deletableGroups;
    }

    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("subSectorNames")
    public List<String> legacySubSectorNames() {
        return subGroupNames;
    }
}
