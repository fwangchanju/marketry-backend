package kr.co.marketry.domain.stock.client;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * 연준·유럽중앙은행·일본은행의 금리 결정 발표문을 받는다. 연준은 공공 저작물, 유럽중앙은행은 출처 표기, 일본은행은 비상업과 출처 표기가 이용 조건이다
 * (2027-01-02 확인).
 */
@Component
@RequiredArgsConstructor
public class PolicyRateClient {
    private static final String USER_AGENT = "Mozilla/5.0";

    private final RestClient restClient;

    /** 발표 전에는 페이지가 아직 없어 비어 있다. */
    public Optional<String> find(String url) {
        try {
            return Optional.ofNullable(restClient
                            .get()
                            .uri(url)
                            .header("User-Agent", USER_AGENT)
                            .retrieve()
                            .body(byte[].class))
                    .map(body -> new String(body, StandardCharsets.UTF_8));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }
}
