package kr.co.marketry.domain.stock.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.domain.stock.dto.StockInfoRequest;
import kr.co.marketry.domain.stock.dto.StockInfoResponse;
import kr.co.marketry.domain.stock.properties.KiwoomProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

class KiwoomInvalidTokenTest {
    private static final String INVALID_TOKEN =
            "{\"return_code\":3,\"return_msg\":\"인증에 실패했습니다[8005:Token이 유효하지 않습니다]\"}";
    private static final String STOCKS = "{\"return_code\":0,\"list\":[{\"code\":\"005930\"}]}";

    private final MutableClock clock = new MutableClock();
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server =
            MockRestServiceServer.bindTo(builder).build();
    private final KiwoomProperties properties = new KiwoomProperties("test-key", "test-secret", null, null);
    private final RestClient restClient = builder.build();
    private final KiwoomApiClient client =
            new KiwoomApiClient(properties, new KiwoomTokenManager(properties, restClient, clock), restClient);

    @ParameterizedTest
    @ValueSource(strings = {"8005", "8031", "8103"})
    void 만료_전에_토큰이_거부되면_새로_받아_한_번_다시_요청한다(String number) {
        issues("first");
        answers("first", withSuccess(STOCKS, MediaType.APPLICATION_JSON));
        answers("first", withSuccess(INVALID_TOKEN.replace("8005", number), MediaType.APPLICATION_JSON));
        issues("second");
        answers("second", withSuccess(STOCKS, MediaType.APPLICATION_JSON));
        post();
        clock.advance(Duration.ofHours(1));

        assertThat(post().list()).hasSize(1);
        server.verify();
    }

    @Test
    void 인증_거부_상태로_와도_새로_받아_다시_요청한다() {
        issues("first");
        answers("first", withSuccess(STOCKS, MediaType.APPLICATION_JSON));
        answers("first", withStatus(HttpStatus.UNAUTHORIZED));
        issues("second");
        answers("second", withSuccess(STOCKS, MediaType.APPLICATION_JSON));
        post();
        clock.advance(Duration.ofHours(1));

        assertThat(client.postFirstPage("ka10099", "/api/dostk/stkinfo", Map.of()))
                .containsKey("list");
        server.verify();
    }

    @Test
    void 방금_받은_토큰도_거부되면_더_받지_않고_실패한다() {
        issues("first");
        answers("first", withSuccess(INVALID_TOKEN, MediaType.APPLICATION_JSON));

        assertThatThrownBy(this::post).isInstanceOf(BadRequestException.class);
        server.verify();
    }

    @Test
    void 앱_키_오류는_토큰을_새로_받지_않는다() {
        issues("first");
        answers("first", withSuccess(STOCKS, MediaType.APPLICATION_JSON));
        answers("first", withSuccess(INVALID_TOKEN.replace("8005", "8001"), MediaType.APPLICATION_JSON));
        post();
        clock.advance(Duration.ofHours(1));

        assertThatThrownBy(this::post).isInstanceOf(BadRequestException.class);
        server.verify();
    }

    private StockInfoResponse post() {
        return client.post(new StockInfoRequest("0"), StockInfoResponse.class);
    }

    private void issues(String token) {
        server.expect(requestTo("https://api.kiwoom.com/oauth2/token"))
                .andRespond(withSuccess(
                        "{\"return_code\":0,\"token\":\"" + token + "\",\"expires_dt\":\"20270101120000\"}",
                        MediaType.APPLICATION_JSON));
    }

    private void answers(String token, ResponseCreator response) {
        server.expect(requestTo("https://api.kiwoom.com/api/dostk/stkinfo"))
                .andExpect(header("authorization", "Bearer " + token))
                .andRespond(response);
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-31T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
