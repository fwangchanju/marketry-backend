package kr.co.marketry.domain.stock.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.properties.QuoteSourceProperties;
import org.junit.jupiter.api.Test;

class QuoteSourcesTest {

    @Test
    void 설정값만_바꾸면_시장의_출처가_바뀐다() {
        QuoteSource first = source("first", 20);
        QuoteSource second = source("second", 50);

        QuoteSources before = new QuoteSources(
                List.of(first, second), new QuoteSourceProperties("first", "first", "first", null, "first"));
        QuoteSources after = new QuoteSources(
                List.of(first, second), new QuoteSourceProperties("second", "first", "second", null, "second"));

        assertThat(before.of(Country.JP)).isSameAs(first);
        assertThat(after.of(Country.JP)).isSameAs(second);
        assertThat(after.of(Country.US)).isSameAs(first);
        assertThat(after.forExchangeRate()).isSameAs(second);
    }

    @Test
    void 설정에_적힌_출처가_없으면_시작하지_않는다() {
        assertThatThrownBy(() -> new QuoteSources(
                        List.of(source("first", 20)),
                        new QuoteSourceProperties("first", "none", "first", null, "first")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("marketry.quote-source.us");
    }

    @Test
    void 묶음_크기가_1보다_작은_출처는_받지_않는다() {
        assertThatThrownBy(() -> new QuoteSources(
                        List.of(source("zero", 0)), new QuoteSourceProperties("zero", "zero", "zero", null, "zero")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 정해지지_않은_시장은_출처를_주지_않는다() {
        QuoteSources sources = QuoteSources.of(source("first", 20));

        assertThatThrownBy(() -> sources.of(Country.KR)).isInstanceOf(IllegalArgumentException.class);
    }

    private static QuoteSource source(String name, int batchSize) {
        QuoteSource source = mock(QuoteSource.class);
        when(source.sourceName()).thenReturn(name);
        when(source.maxBatchSize()).thenReturn(batchSize);
        return source;
    }
}
