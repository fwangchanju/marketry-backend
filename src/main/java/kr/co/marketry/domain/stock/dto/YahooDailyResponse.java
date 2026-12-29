package kr.co.marketry.domain.stock.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;

// 야후 차트의 날짜별 값. 가격은 분할을 반영한 값으로 온다.
@JsonIgnoreProperties(ignoreUnknown = true)
public record YahooDailyResponse(Chart chart) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Chart(List<Result> result) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Result(List<Long> timestamp, Indicators indicators, Meta meta, Events events) {
        public Result(List<Long> timestamp, Indicators indicators, Meta meta) {
            this(timestamp, indicators, meta, null);
        }
    }

    /** 그 기간의 분할·병합. 키는 분할 시각이고, 없으면 events 자체가 오지 않는다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Events(Map<String, Split> splits) {}

    /** 5대 1 분할이면 numerator 5, denominator 1이다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Split(Long date, Double numerator, Double denominator) {}

    /** exchangeTimezoneName은 그 거래소의 시간대(예: America/New_York)다. 일봉 날짜를 거래소 달력으로 읽는 데 쓴다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Meta(String exchangeTimezoneName) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Indicators(List<Quote> quote) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Quote(
            List<Double> open, List<Double> high, List<Double> low, List<Double> close, List<Long> volume) {}
}
