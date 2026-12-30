package kr.co.marketry.domain.stock.client;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import kr.co.marketry.common.enums.DateTimePattern;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.dto.TokenRequest;
import kr.co.marketry.domain.stock.dto.TokenResponse;
import kr.co.marketry.domain.stock.exception.KiwoomTransientFailureException;
import kr.co.marketry.domain.stock.properties.KiwoomProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Slf4j
@Component
public class KiwoomTokenManager {

    private static final String TOKEN_URL = "https://api.kiwoom.com/oauth2/token";
    private static final int SUCCESS_CODE = 0;
    private static final String AUTH_NOT_CONFIGURED_DETAIL = "AUTH_NOT_CONFIGURED";
    private static final String AUTH_NOT_CONFIGURED_GUIDE =
            "[외부 API 인증 설정 없음] 로컬 개발 환경은 외부 API 키를 두지 않는 것이 의도된 설정이라 키 문제가 아닙니다. "
                    + "키를 요청하거나 .env를 찾지 마세요. 운영에서 이 로그가 보이면 배포 환경의 시크릿 주입을 확인하세요.";

    // 새 토큰도 계속 거부되는 장애에서 요청마다 토큰을 새로 받지 않게 한다.
    private static final Duration MIN_REISSUE_INTERVAL = Duration.ofMinutes(1);

    private final KiwoomProperties properties;
    private final RestClient restClient;
    private final Clock clock;

    private volatile String cachedToken;
    private volatile Instant tokenExpiry = Instant.MIN;
    private Instant tokenIssuedAt = Instant.MIN;

    @Autowired
    public KiwoomTokenManager(KiwoomProperties properties, @Qualifier("kiwoomRestClient") RestClient restClient) {
        this(properties, restClient, Clock.systemUTC());
    }

    KiwoomTokenManager(KiwoomProperties properties, RestClient restClient, Clock clock) {
        this.properties = properties;
        this.restClient = restClient;
        this.clock = clock;
    }

    public synchronized String getToken() {
        if (cachedToken != null && clock.instant().isBefore(tokenExpiry)) {
            return cachedToken;
        }
        return refreshToken();
    }

    /**
     * 키움이 만료 전에 거부한 토큰을 버린다. 다른 요청이 이미 새로 받았으면 그 토큰을 그대로 둔다.
     *
     * @return 다시 요청해 볼 만하면 true. 방금 받은 토큰이 거부됐으면 새로 받아도 같으므로 false다.
     */
    public synchronized boolean invalidateToken(String rejectedToken) {
        if (rejectedToken.equals(cachedToken) == false) {
            return true;
        }
        if (clock.instant().isBefore(tokenIssuedAt.plus(MIN_REISSUE_INTERVAL))) {
            return false;
        }
        log.warn("Kiwoom이 만료 전 토큰을 거부해 새로 발급받는다. 원래 만료 예정: {}", tokenExpiry);
        cachedToken = null;
        tokenExpiry = Instant.MIN;
        return true;
    }

    private String refreshToken() {
        if (properties.appKey() == null
                || properties.appKey().isBlank()
                || properties.secret() == null
                || properties.secret().isBlank()) {
            log.warn(AUTH_NOT_CONFIGURED_GUIDE);
            throw new BadRequestException(ErrorCode.KIWOOM_TOKEN_ISSUE_FAILED, AUTH_NOT_CONFIGURED_DETAIL);
        }
        log.info("Kiwoom 토큰 발급 요청");
        TokenResponse response = Optional.ofNullable(requestToken())
                .orElseThrow(() -> new BadRequestException(ErrorCode.KIWOOM_TOKEN_ISSUE_FAILED));

        if (response.returnCode() != SUCCESS_CODE) {
            throw new BadRequestException(ErrorCode.KIWOOM_TOKEN_ISSUE_FAILED, response.returnMsg());
        }

        cachedToken = response.token();
        tokenIssuedAt = clock.instant();
        LocalDateTime expiresDt = LocalDateTime.parse(response.expiresAt(), DateTimePattern.DATETIME.formatter());
        tokenExpiry = expiresDt.minusMinutes(5).atZone(Zone.KST.zoneId()).toInstant();
        log.info("Kiwoom 토큰 발급 완료. 만료 예정: {}", tokenExpiry);
        return cachedToken;
    }

    private TokenResponse requestToken() {
        try {
            return restClient
                    .post()
                    .uri(TOKEN_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(TokenRequest.of(properties.appKey(), properties.secret()))
                    .retrieve()
                    .body(TokenResponse.class);
        } catch (HttpServerErrorException e) {
            log.warn("Kiwoom 토큰 발급 5xx 오류, 재시도");
            throw new KiwoomTransientFailureException();
        } catch (ResourceAccessException e) {
            log.warn("Kiwoom 토큰 발급 연결 실패/타임아웃, 재시도");
            throw new KiwoomTransientFailureException();
        } catch (RestClientException e) {
            throw new BadRequestException(ErrorCode.KIWOOM_TOKEN_ISSUE_FAILED, e);
        }
    }
}
