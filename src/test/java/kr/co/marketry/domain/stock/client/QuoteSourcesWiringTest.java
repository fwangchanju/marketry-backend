package kr.co.marketry.domain.stock.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Properties;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.properties.QuoteSourceProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.web.client.RestClient;

/** 실제 설정 파일의 출처 값으로 스프링이 출처를 묶는지 본다. 서버 전체를 띄우지 않고 출처 부분만 올린다. */
class QuoteSourcesWiringTest {

    @Test
    void 설정_파일의_값으로_세_시장_모두_야후를_고른다() throws IOException {
        Properties properties = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));

        new ApplicationContextRunner()
                .withUserConfiguration(Wiring.class)
                .withPropertyValues(
                        "marketry.quote-source.jp=" + properties.getProperty("marketry.quote-source.jp"),
                        "marketry.quote-source.us=" + properties.getProperty("marketry.quote-source.us"),
                        "marketry.quote-source.exchange-rate="
                                + properties.getProperty("marketry.quote-source.exchange-rate"),
                        "marketry.quote-source.tw-index=" + properties.getProperty("marketry.quote-source.tw-index"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    QuoteSources sources = context.getBean(QuoteSources.class);
                    assertThat(sources.of(Country.JP)).isInstanceOf(YahooFinanceQuoteClient.class);
                    assertThat(sources.of(Country.US)).isInstanceOf(YahooFinanceQuoteClient.class);
                    assertThat(sources.forExchangeRate()).isInstanceOf(YahooFinanceQuoteClient.class);
                });
    }

    @Test
    void 없는_출처_이름이면_시작하지_않는다() {
        new ApplicationContextRunner()
                .withUserConfiguration(Wiring.class)
                .withPropertyValues(
                        "marketry.quote-source.jp=none",
                        "marketry.quote-source.us=yahoo",
                        "marketry.quote-source.exchange-rate=yahoo",
                        "marketry.quote-source.tw-index=yahoo")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration
    @EnableConfigurationProperties(QuoteSourceProperties.class)
    @Import({YahooFinanceQuoteClient.class, QuoteSources.class})
    static class Wiring {
        @Bean
        RestClient restClient() {
            return RestClient.create();
        }
    }
}
