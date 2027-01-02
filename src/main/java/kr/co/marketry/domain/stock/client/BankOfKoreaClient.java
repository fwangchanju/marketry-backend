package kr.co.marketry.domain.stock.client;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.dto.BankOfKoreaResponse;
import kr.co.marketry.domain.stock.properties.BankOfKoreaProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** 한국은행 통계(ECOS)의 기준금리. 공공데이터포털에 이용 허락 범위 제한 없음으로 등록돼 있다(2027-01-02 확인). */
@Component
@RequiredArgsConstructor
public class BankOfKoreaClient {
    private static final String URL =
            "https://ecos.bok.or.kr/api/StatisticSearch/{key}/json/kr/1/1/722Y001/D/{date}/{date}/0101000";
    private static final String NO_DATA = "INFO-200";

    private final RestClient restClient;
    private final BankOfKoreaProperties properties;

    /** 그날의 기준금리(%). 아직 올라오지 않았으면 비어 있다. */
    public Optional<BigDecimal> findBaseRate(LocalDate date) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw failure("열쇠 없음");
        }
        BankOfKoreaResponse response = fetch(date.format(DateTimeFormatter.BASIC_ISO_DATE));
        if (response.statistics() != null) {
            return Optional.of(
                    new BigDecimal(response.statistics().row().getFirst().value()));
        }
        if (NO_DATA.equals(response.result().code())) {
            return Optional.empty();
        }
        throw failure(response.result().code());
    }

    // 주소에 열쇠가 들어 있어, 주소가 적힌 원래 예외는 넘기지 않고 종류만 남긴다.
    private BankOfKoreaResponse fetch(String date) {
        try {
            return Optional.ofNullable(restClient
                            .get()
                            .uri(URL, properties.apiKey(), date, date)
                            .retrieve()
                            .body(BankOfKoreaResponse.class))
                    .orElseThrow(() -> failure("빈 응답"));
        } catch (RestClientException e) {
            throw failure(e.getClass().getSimpleName());
        }
    }

    private static BadRequestException failure(String reason) {
        return new BadRequestException(ErrorCode.MARKET_EVENT_COLLECT_FAILED, "ECOS", reason);
    }
}
