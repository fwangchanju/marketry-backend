package kr.co.marketry.domain.mine.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record StockGroupItem(String stockCode, String stockName, String groupName) {
    // 2027-01-01에 group으로 바꾸기 전 이름. 그때 열려 있던 화면을 위해 한동안 같이 보낸다.
    @JsonProperty("sectorName")
    public String legacySectorName() {
        return groupName;
    }
}
