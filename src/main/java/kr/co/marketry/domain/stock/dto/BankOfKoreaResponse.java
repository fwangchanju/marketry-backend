package kr.co.marketry.domain.stock.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** 한국은행 통계(ECOS) 조회 응답. 자료가 없거나 실패하면 statistics 대신 result가 온다. */
public record BankOfKoreaResponse(
        @JsonProperty("StatisticSearch") Statistics statistics,
        @JsonProperty("RESULT") Result result) {

    public record Statistics(List<Row> row) {}

    public record Row(
            @JsonProperty("TIME") String time,
            @JsonProperty("DATA_VALUE") String value) {}

    public record Result(@JsonProperty("CODE") String code) {}
}
