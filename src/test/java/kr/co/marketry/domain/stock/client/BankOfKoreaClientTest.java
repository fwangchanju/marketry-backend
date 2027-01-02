package kr.co.marketry.domain.stock.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.time.LocalDate;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.domain.stock.properties.BankOfKoreaProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

class BankOfKoreaClientTest {
    private static final String KEY = "TESTKEY";
    private static final LocalDate DATE = LocalDate.of(2027, 1, 14);

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server =
            MockRestServiceServer.bindTo(builder).build();
    private final BankOfKoreaClient client = new BankOfKoreaClient(builder.build(), new BankOfKoreaProperties(KEY));

    @Test
    void 그날의_기준금리를_읽는다() {
        givenResponse(
                json(
                        "{\"StatisticSearch\":{\"list_total_count\":1,\"row\":[{\"TIME\":\"20270114\",\"DATA_VALUE\":\"3.5\"}]}}"));

        assertThat(client.findBaseRate(DATE).orElseThrow()).isEqualByComparingTo("3.5");
    }

    @Test
    void 아직_올라오지_않았으면_비어_있다() {
        givenResponse(json("{\"RESULT\":{\"CODE\":\"INFO-200\",\"MESSAGE\":\"해당하는 데이터가 없습니다.\"}}"));

        assertThat(client.findBaseRate(DATE)).isEmpty();
    }

    @Test
    void 열쇠가_틀리면_빈_값으로_넘기지_않고_알린다() {
        givenResponse(json("{\"RESULT\":{\"CODE\":\"INFO-100\",\"MESSAGE\":\"인증키가 유효하지 않습니다.\"}}"));

        assertThatThrownBy(() -> client.findBaseRate(DATE)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void 연결에_실패해도_예외에_열쇠를_남기지_않는다() {
        givenResponse(withException(new IOException("연결 실패")));

        assertThatThrownBy(() -> client.findBaseRate(DATE)).isInstanceOfSatisfying(BadRequestException.class, e -> {
            assertThat(e.getCause()).isNull();
            assertThat(e.createLogMessage()).doesNotContain(KEY);
        });
    }

    private void givenResponse(ResponseCreator response) {
        server.expect(requestTo("https://ecos.bok.or.kr/api/StatisticSearch/" + KEY
                        + "/json/kr/1/1/722Y001/D/20270114/20270114/0101000"))
                .andRespond(response);
    }

    private static ResponseCreator json(String body) {
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }
}
