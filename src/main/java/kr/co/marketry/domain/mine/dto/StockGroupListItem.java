package kr.co.marketry.domain.mine.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import kr.co.marketry.common.enums.Market;

public record StockGroupListItem(
        String stockCode,
        Market market,
        String stockName,
        boolean nxtEnabled,
        String alias,
        BigDecimal totalMarketValue,
        String marketValueTier,
        String industryName,
        String parentGroupName,
        String groupName,
        Long groupId) {
    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("parentSectorName")
    public String legacyParentSectorName() {
        return parentGroupName;
    }

    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("sectorName")
    public String legacySectorName() {
        return groupName;
    }

    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("sectorId")
    public Long legacySectorId() {
        return groupId;
    }
}
