package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.Quote;
import kr.co.marketry.domain.stock.client.QuoteSourceFixtures;
import kr.co.marketry.domain.stock.client.QuoteSources;
import org.junit.jupiter.api.Test;

class ExchangeRateServiceTest {
    private static final Instant RATE_TIME = Instant.parse("2026-12-05T00:30:00Z");

    private final QuoteSource yahooClient = QuoteSourceFixtures.mockSource();
    private final ExchangeRateService service = new ExchangeRateService(QuoteSources.of(yahooClient));

    @Test
    void 미국은_달러_일본은_엔_대만은_대만달러_환율을_시장별로_담는다() {
        // given
        when(yahooClient.fetchQuote(Instrument.exchangeRate(Country.US))).thenReturn(quote("1318.08"));
        when(yahooClient.fetchQuote(Instrument.exchangeRate(Country.JP))).thenReturn(quote("8.18"));
        when(yahooClient.fetchQuote(Instrument.exchangeRate(Country.TW))).thenReturn(quote("39.94"));

        // when
        service.refresh();

        // then
        assertThat(service.findRates().get("USA").krwRate()).isEqualByComparingTo("1318.08");
        assertThat(service.findRates().get("JAPAN").krwRate()).isEqualByComparingTo("8.18");
        assertThat(service.findRates().get("TAIWAN").krwRate()).isEqualByComparingTo("39.94");
        assertThat(service.findRates().get("USA").rateTime()).isEqualTo(RATE_TIME);
    }

    @Test
    void 받기에_실패하면_이전_값을_그대로_둔다() {
        // given
        when(yahooClient.fetchQuote(Instrument.exchangeRate(Country.US))).thenReturn(quote("1318.08"));
        when(yahooClient.fetchQuote(Instrument.exchangeRate(Country.JP))).thenReturn(quote("8.18"));
        service.refresh();
        when(yahooClient.fetchQuote(Instrument.exchangeRate(Country.US))).thenThrow(new RuntimeException("야후 막힘"));
        when(yahooClient.fetchQuote(Instrument.exchangeRate(Country.JP))).thenReturn(quote("8.20"));

        // when
        service.refresh();

        // then
        assertThat(service.findRates().get("USA").krwRate()).isEqualByComparingTo("1318.08");
        assertThat(service.findRates().get("JAPAN").krwRate()).isEqualByComparingTo("8.20");
    }

    @Test
    void 한_번도_받지_못한_시장은_결과에서_빠진다() {
        // given
        when(yahooClient.fetchQuote(Instrument.exchangeRate(Country.US))).thenThrow(new RuntimeException("야후 막힘"));
        when(yahooClient.fetchQuote(Instrument.exchangeRate(Country.JP))).thenReturn(quote("8.18"));

        // when
        service.refresh();

        // then
        assertThat(service.findRates()).containsOnlyKeys("JAPAN");
    }

    private static Quote quote(String price) {
        return new Quote(new BigDecimal(price), new BigDecimal(price), RATE_TIME);
    }
}
