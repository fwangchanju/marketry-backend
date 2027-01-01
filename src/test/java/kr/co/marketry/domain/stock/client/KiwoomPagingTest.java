package kr.co.marketry.domain.stock.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import kr.co.marketry.domain.stock.dto.StockInfoRequest;
import kr.co.marketry.domain.stock.dto.StockInfoResponse;
import kr.co.marketry.domain.stock.properties.KiwoomProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class KiwoomPagingTest {

    @Test
    void 종목_목록이_여러_쪽으로_나뉘어_와도_모두_합친다() {
        // given
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var tokens = mock(KiwoomTokenManager.class);
        when(tokens.getToken()).thenReturn("test-token");
        var client = new KiwoomApiClient(
                new KiwoomProperties("test-key", "test-secret", null, null), tokens, builder.build());
        var request = new StockInfoRequest("0");
        String url = "https://api.kiwoom.com" + request.path();
        server.expect(requestTo(url))
                .andRespond(withSuccess(
                                "{\"return_code\":0,\"list\":[{\"code\":\"000001\"},{\"code\":\"000002\"}]}",
                                MediaType.APPLICATION_JSON)
                        .header("cont-yn", "Y")
                        .header("next-key", "next"));
        server.expect(requestTo(url))
                .andExpect(header("next-key", "next"))
                .andRespond(withSuccess(
                        "{\"return_code\":0,\"list\":[{\"code\":\"000003\"}]}", MediaType.APPLICATION_JSON));

        // when
        StockInfoResponse response = client.post(request, StockInfoResponse.class);

        // then
        assertThat(response.list())
                .extracting(StockInfoResponse.StockItem::code)
                .containsExactly("000001", "000002", "000003");
        server.verify();
    }
}
