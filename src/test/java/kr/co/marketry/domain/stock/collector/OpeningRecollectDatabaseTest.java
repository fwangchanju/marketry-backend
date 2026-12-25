package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.stock.client.KoreaQuoteSource;
import kr.co.marketry.domain.stock.client.KoreaQuoteSources;
import kr.co.marketry.domain.stock.enums.ExchangeType;
import kr.co.marketry.domain.stock.repository.MarketOverviewSnapshotRepository;
import kr.co.marketry.domain.stock.repository.SectorPriceSnapshotRepository;
import kr.co.marketry.domain.stock.service.SectorPriceCacheService;
import kr.co.marketry.domain.stock.service.StockInfoCacheService;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class OpeningRecollectDatabaseTest extends DatabaseTest {

    @Autowired
    private StockInfoCacheService stockInfoCacheService;

    @Autowired
    private MarketOverviewSnapshotRepository overviewRepository;

    @Autowired
    private SectorPriceSnapshotRepository priceRepository;

    @Autowired
    private SectorPriceCacheService priceCacheService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final KoreaQuoteSource source = Mockito.mock(KoreaQuoteSource.class);
    private MarketSnapshotCollector collector;
    private String stockCode;

    @BeforeEach
    void 수집기를_만든다() {
        stockCode = createKoreanStock();
        when(source.sourceName()).thenReturn("test");
        collector = new MarketSnapshotCollector(
                KoreaQuoteSources.of(source),
                stockInfoCacheService,
                overviewRepository,
                priceRepository,
                priceCacheService,
                transactionTemplate);
    }

    @Test
    void 개장_칸을_다시_받으면_지수와_종목과_캐시가_새_값이고_앞_시각은_그대로다() {
        LocalDateTime opening = LocalDateTime.of(2026, 3, 3, 9, 0);
        quote("100", "0");
        collector.collect(opening.minusMinutes(5));
        collector.collect(opening);

        quote("103", "3");
        collector.recollectOpening(opening);

        assertThat(indexAt(opening)).isEqualByComparingTo("103");
        assertThat(cachedPriceAt(opening)).isEqualByComparingTo("103");
        assertThat(priceRepository.findByMarketTypeInAndSnapshotTime(List.of(Market.KOSPI), opening))
                .hasSize(1);
        assertThat(indexAt(opening.minusMinutes(5))).isEqualByComparingTo("100");
        assertThat(cachedPriceAt(opening.minusMinutes(5))).isEqualByComparingTo("100");
    }

    @Test
    void 다시_받지_못하면_먼저_저장한_값이_남는다() {
        LocalDateTime opening = LocalDateTime.of(2026, 3, 4, 9, 0);
        quote("100", "0");
        collector.collect(opening);

        when(source.fetchMarketPrices(any(), any(), any())).thenThrow(new IllegalStateException("응답 없음"));

        assertThatThrownBy(() -> collector.recollectOpening(opening)).isInstanceOf(IllegalStateException.class);
        assertThat(indexAt(opening)).isEqualByComparingTo("100");
        assertThat(cachedPriceAt(opening)).isEqualByComparingTo("100");
    }

    private void quote(String price, String change) {
        BigDecimal value = new BigDecimal(price);
        BigDecimal changed = new BigDecimal(change);
        when(source.fetchMarketOverview(any()))
                .thenReturn(new KoreaQuoteSource.MarketOverview(
                        value, changed, changed, BigDecimal.ONE, "", 1, 0, 0, 0, 0));
        when(source.fetchMarketPrices(any(), any(), any()))
                .thenReturn(List.of(
                        new KoreaQuoteSource.StockPrice(stockCode, ExchangeType.SOR, "시험", value, changed, changed)));
    }

    private BigDecimal indexAt(LocalDateTime time) {
        return overviewRepository.findBySnapshotTime(time).stream()
                .filter(overview -> overview.getMarketType() == Market.KOSPI)
                .findFirst()
                .orElseThrow()
                .getIndexValue();
    }

    private BigDecimal cachedPriceAt(LocalDateTime time) {
        return priceCacheService.getCache(Market.KOSPI, time).get(stockCode).currentPrice();
    }
}
