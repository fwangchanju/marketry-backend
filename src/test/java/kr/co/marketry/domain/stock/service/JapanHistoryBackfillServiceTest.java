package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import kr.co.marketry.domain.stock.client.QuoteSourceFixtures;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.repository.HistoryBackfillProgressRepository;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import org.junit.jupiter.api.Test;

class JapanHistoryBackfillServiceTest {
    private final OverseasStockQuoteRepository quotes = mock(OverseasStockQuoteRepository.class);
    private final JapanHistoryBackfillService service = new JapanHistoryBackfillService(
            QuoteSources.of(QuoteSourceFixtures.mockSource()),
            quotes,
            mock(OverseasStockDailyRepository.class),
            mock(MarketIndexDailyRepository.class),
            mock(HistoryBackfillProgressRepository.class));

    @Test
    void 새_종목만_받으면_저장된_시세가_하나도_없는_종목만_고른다() {
        when(quotes.existsByIdMarketAndIdStockCode(eq("JAPAN"), anyString())).thenReturn(true);
        when(quotes.existsByIdMarketAndIdStockCode("JAPAN", "7182")).thenReturn(false);

        assertThat(service.newItems()).containsExactly("7182");
    }
}
