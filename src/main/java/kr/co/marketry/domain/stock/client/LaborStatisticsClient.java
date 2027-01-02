package kr.co.marketry.domain.stock.client;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.dto.LaborStatisticsResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** 미국 노동부 통계국(BLS)의 공개 API. 열쇠가 필요 없는 대신 하루 25번까지다. 이용 조건은 출처를 적는 것이다(2027-01-02 확인). */
@Component
@RequiredArgsConstructor
public class LaborStatisticsClient {
    private static final String URL = "https://api.bls.gov/publicAPI/v1/timeseries/data/";
    private static final String SUCCEEDED = "REQUEST_SUCCEEDED";

    private final RestClient restClient;

    public List<LaborStatisticsResponse.Series> fetch(List<String> seriesIds, int startYear, int endYear) {
        return Optional.ofNullable(restClient
                        .post()
                        .uri(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of(
                                "seriesid",
                                seriesIds,
                                "startyear",
                                String.valueOf(startYear),
                                "endyear",
                                String.valueOf(endYear)))
                        .retrieve()
                        .body(LaborStatisticsResponse.class))
                .filter(response -> SUCCEEDED.equals(response.status()))
                .orElseThrow(() -> new BadRequestException(ErrorCode.MARKET_EVENT_COLLECT_FAILED, "BLS"))
                .results()
                .series();
    }
}
