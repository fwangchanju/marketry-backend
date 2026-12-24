package kr.co.marketry.domain.stock.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.util.List;
import java.util.Properties;
import kr.co.marketry.domain.stock.properties.QuoteSourceProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

class KoreaQuoteSourcesTest {
    private final KiwoomKoreaQuoteSource kiwoom = new KiwoomKoreaQuoteSource(mock(KiwoomApiClient.class));

    @Test
    void 설정_파일의_값으로_키움을_고른다() throws IOException {
        Properties properties = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));
        String name = properties.getProperty("marketry.quote-source.kr");

        var sources = new KoreaQuoteSources(List.of(kiwoom), new QuoteSourceProperties(null, null, null, name, null));

        assertThat(sources.get()).isSameAs(kiwoom);
    }

    @Test
    void 없는_출처_이름이면_시작하지_않는다() {
        assertThatThrownBy(() -> new KoreaQuoteSources(
                        List.of(kiwoom), new QuoteSourceProperties(null, null, null, "none", null)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() ->
                        new KoreaQuoteSources(List.of(kiwoom), new QuoteSourceProperties(null, null, null, null, null)))
                .isInstanceOf(IllegalStateException.class);
    }
}
