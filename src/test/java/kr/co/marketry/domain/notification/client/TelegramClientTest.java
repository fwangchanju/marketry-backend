package kr.co.marketry.domain.notification.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.channels.ClosedChannelException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import kr.co.marketry.domain.notification.exception.TelegramSendException;
import kr.co.marketry.domain.notification.properties.TelegramProperties;
import kr.co.marketry.domain.view.enums.AverageMode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class TelegramClientTest {

    private static final String BOT_TOKEN = "123456:SECRET-TOKEN";

    private final TelegramProperties properties =
            new TelegramProperties(BOT_TOKEN, "chat", "dev-chat", 10, 15, 15, AverageMode.SIMPLE, true);

    private TelegramClient clientFailingWith(IOException failure) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(once(), anything()).andRespond(withException(failure));
        return new TelegramClient(properties, builder.build(), new ObjectMapper());
    }

    @Test
    void sendPhoto_연결이_취소되면_진단_정보를_예외_메시지에_담는다() {
        TelegramClient client = clientFailingWith(new IOException("Request cancelled", new ClosedChannelException()));

        assertThatThrownBy(() -> client.sendPhoto("chat", new byte[2048], "caption"))
                .isInstanceOf(TelegramSendException.class)
                .hasMessageContaining("ResourceAccessException")
                .hasMessageContaining("Request cancelled")
                .hasMessageContaining("진단: 소요 ")
                .hasMessageContaining("전송 2048B")
                .hasMessageContaining("원인 체인 IOException(Request cancelled) > ClosedChannelException(null)")
                .hasMessageContaining("중단 표시 false");
    }

    @Test
    void sendPhoto_원인_체인에_토큰이_섞여_있어도_마스킹한다() {
        TelegramClient client =
                clientFailingWith(new IOException("https://api.telegram.org/bot" + BOT_TOKEN + "/sendPhoto 연결 끊김"));

        assertThatThrownBy(() -> client.sendPhoto("chat", new byte[10], null))
                .isInstanceOf(TelegramSendException.class)
                .message()
                .doesNotContain(BOT_TOKEN)
                .contains("bot***");
    }

    @Test
    void sendMessage_전송_크기는_UTF8_바이트_수로_센다() {
        TelegramClient client = clientFailingWith(new IOException("끊김"));

        assertThatThrownBy(() -> client.sendMessage("chat", "가나다"))
                .isInstanceOf(TelegramSendException.class)
                .hasMessageContaining("전송 9B");
    }

    private JsonNode sentBody(String text) throws IOException {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AtomicReference<String> body = new AtomicReference<>();
        server.expect(once(), anything())
                .andExpect(request -> body.set(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withSuccess());
        new TelegramClient(properties, builder.build(), new ObjectMapper()).sendMessage("chat", text);
        return new ObjectMapper().readTree(body.get());
    }

    @Test
    void sendMessage_꺾쇠가_섞인_오류_원문도_서식_해석_없이_그대로_보낸다() throws IOException {
        String text = "502 Bad Gateway: \"<html><head>S&P</head></html>\"";

        JsonNode body = sentBody(text);

        assertThat(body.get("text").asText()).isEqualTo(text);
        assertThat(body.has("parse_mode")).isFalse();
    }

    @Test
    void sendMessage_4096자까지는_그대로_보내고_넘으면_앞부분만_보낸다() throws IOException {
        String fits = "가".repeat(4096);

        assertThat(sentBody(fits).get("text").asText()).isEqualTo(fits);
        assertThat(sentBody("⚠️ 수집 실패\n" + fits).get("text").asText())
                .hasSize(4096)
                .startsWith("⚠️ 수집 실패\n가")
                .endsWith("가\n…(이하 생략)");
    }

    @Test
    void sendMessage_긴_글을_자를_때_이모지를_반으로_자르지_않는다() throws IOException {
        for (String prefix : List.of("", "가")) {
            String sent = sentBody(prefix + "😀".repeat(3000)).get("text").asText();

            assertThat(sent.length()).isLessThanOrEqualTo(4096);
            assertThat(sent).endsWith("😀\n…(이하 생략)");
        }
    }

    @Test
    void sendMediaGroup_전송_크기는_사진_바이트_수의_합이다() {
        TelegramClient client = clientFailingWith(new IOException("끊김"));

        assertThatThrownBy(() -> client.sendMediaGroup("chat", List.of(new byte[100], new byte[250]), "caption"))
                .isInstanceOf(TelegramSendException.class)
                .hasMessageContaining("전송 350B");
    }

    @Test
    void sendPhoto_원인이_없는_실패는_원인_체인을_없음으로_적는다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(once(), anything()).andRespond(request -> {
            throw new IllegalStateException("직접 던진 실패");
        });
        TelegramClient client = new TelegramClient(properties, builder.build(), new ObjectMapper());

        assertThatThrownBy(() -> client.sendPhoto("chat", new byte[1], null))
                .isInstanceOf(TelegramSendException.class)
                .hasMessageContaining("원인 체인 없음");
    }
}
