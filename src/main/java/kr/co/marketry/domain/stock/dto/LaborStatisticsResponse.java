package kr.co.marketry.domain.stock.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** 미국 노동부 통계국(BLS) 공개 API의 응답. 쓰는 칸만 받는다. */
public record LaborStatisticsResponse(
        String status, @JsonProperty("Results") Results results) {

    public record Results(List<Series> series) {}

    public record Series(@JsonProperty("seriesID") String seriesId, List<Observation> data) {}

    /** period는 M01~M12이고, 발표하지 못한 달의 value는 "-"다. */
    public record Observation(String year, String period, String value) {}
}
