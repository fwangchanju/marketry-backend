package kr.co.marketry.domain.stock.collector;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.stock.client.KoreaQuoteSource;
import kr.co.marketry.domain.stock.client.KoreaQuoteSources;
import kr.co.marketry.domain.stock.entity.MarketOverviewSnapshot;
import kr.co.marketry.domain.stock.entity.SectorPriceSnapshot;
import kr.co.marketry.domain.stock.entity.StockInfo;
import kr.co.marketry.domain.stock.enums.StockMarketCode;
import kr.co.marketry.domain.stock.repository.MarketOverviewSnapshotRepository;
import kr.co.marketry.domain.stock.repository.SectorPriceSnapshotRepository;
import kr.co.marketry.domain.stock.service.SectorPriceCacheService;
import kr.co.marketry.domain.stock.service.StockInfoCacheService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Component
@RequiredArgsConstructor
public class MarketSnapshotCollector {

    /**
     * 시장 스냅샷 수집 — 지수 요약과 종목별 시세는 한국 시세 창구에서 받는다(출처는 설정값으로 고름).
     * stockInfoCache — 저장 대상(코스피·코스닥 주권) 판정
     */
    private final KoreaQuoteSources koreaQuoteSources;

    private final StockInfoCacheService stockInfoCacheService;
    private final MarketOverviewSnapshotRepository marketOverviewSnapshotRepository;
    private final SectorPriceSnapshotRepository sectorPriceSnapshotRepository;
    private final SectorPriceCacheService sectorPriceCacheService;
    private final TransactionTemplate transactionTemplate;

    // 마켓별로 독립된 트랜잭션. 종목 가격이 실패하면 그대로 예외를 던져서(catch 안 함) 이후 마켓은 시도하지 않고,
    // 호출부(CollectionScheduler.run())가 한 곳에서만 escalate한다.
    // 지수 현재가는 실패해도 종목 가격은 먼저 저장하고, 모든 마켓을 돈 뒤 그 실패를 던져 재시도·알림이 되게 한다.
    // 키움이 지수 현재가(ka20001)에만 내부 오류(return_code 7, [1631])를 반복해 지도 칸까지 비던 일 때문이다(2026-12-01 15:00·15:10·15:20).
    // 재시도 때는 이미 저장한 종목 가격을 건너뛰고 지수만 다시 받는다.
    @Retryable(retryFor = Exception.class, maxAttempts = 5, backoff = @Backoff(delay = 10000))
    public void collect(LocalDateTime snapshotTime) {
        Map<String, StockInfo> stockInfoCache = stockInfoCacheService.getCache();

        RuntimeException overviewFailure = null;
        for (Market market : Market.values()) {
            try {
                transactionTemplate.executeWithoutResult(status -> collectMarketOverview(market, snapshotTime));
            } catch (RuntimeException e) {
                log.warn("지수 현재가 수집 실패, 종목 가격은 계속 수집: market={}, snapshotTime={}", market, snapshotTime);
                if (overviewFailure == null) {
                    overviewFailure = e;
                }
            }
            transactionTemplate.executeWithoutResult(
                    status -> collectSectorPrice(market, snapshotTime, stockInfoCache));
            warmSectorPriceCache(market, snapshotTime);
        }
        if (overviewFailure != null) {
            throw overviewFailure;
        }
    }

    /**
     * 개장 시각 칸을 다시 받아 바꾼다. 개장 정각에 받으면 키움이 지수는 전일 종가를, 종목은 개장 전 값을 준다(2026-12-26 확인:
     * 103거래일 동안 09:00:29까지 받은 지수는 모두 전일 값, 09:00:30부터는 모두 정상). 새 값을 다 받은 뒤에 지우고 넣으므로, 받지 못하면
     * 먼저 저장한 값이 그대로 남는다.
     */
    @Retryable(retryFor = Exception.class, maxAttempts = 5, backoff = @Backoff(delay = 10000))
    public void recollectOpening(LocalDateTime snapshotTime) {
        Map<String, StockInfo> stockInfoCache = stockInfoCacheService.getCache();
        for (Market market : Market.values()) {
            MarketOverviewSnapshot overview = fetchMarketOverview(market, snapshotTime);
            List<SectorPriceSnapshot> prices = fetchSectorPrices(market, snapshotTime, stockInfoCache);
            transactionTemplate.executeWithoutResult(status -> {
                marketOverviewSnapshotRepository.deleteByMarketAndSnapshotTime(market, snapshotTime);
                marketOverviewSnapshotRepository.save(overview);
                sectorPriceSnapshotRepository.deleteByMarketAndSnapshotTime(market, snapshotTime);
                sectorPriceSnapshotRepository.saveAll(prices);
            });
            sectorPriceCacheService.evict(market, snapshotTime);
            warmSectorPriceCache(market, snapshotTime);
        }
    }

    // 결정 5의 캐시 적재(워밍) — 마켓 트랜잭션이 커밋된 직후, 그 마켓에 대해 캐시 메서드를 한 번 불러
    // DB에서 다시 읽어 캐시에 채운다. collectSectorPrice의 API 응답을 직접 넣지 않는 이유는, 그 메서드가
    // 행이 이미 있으면 저장을 건너뛰면서도 API 응답은 그대로 돌려주기 때문이다(응답과 DB가 다를 수 있음).
    // 적재는 성능 최적화지 정확성 조건이 아니라, 실패해도 수집 자체를 실패로 만들면 안 된다 — 읽을 때
    // 캐시에 없으면 DB에서 그냥 읽는다.
    private void warmSectorPriceCache(Market market, LocalDateTime snapshotTime) {
        try {
            sectorPriceCacheService.getCache(market, snapshotTime);
        } catch (Exception e) {
            log.warn("섹터 가격 캐시 적재 실패: market={}, snapshotTime={}", market, snapshotTime, e);
        }
    }

    private void collectMarketOverview(Market market, LocalDateTime snapshotTime) {
        if (marketOverviewSnapshotRepository.existsByMarketTypeAndSnapshotTime(market, snapshotTime)) {
            return;
        }
        marketOverviewSnapshotRepository.save(fetchMarketOverview(market, snapshotTime));
    }

    private MarketOverviewSnapshot fetchMarketOverview(Market market, LocalDateTime snapshotTime) {
        KoreaQuoteSource.MarketOverview overview = koreaQuoteSources.get().fetchMarketOverview(market);
        return MarketOverviewSnapshot.create(
                market,
                snapshotTime,
                overview.indexValue(),
                overview.changeValue(),
                overview.changeRate(),
                overview.tradeValue(),
                overview.statusCode(),
                overview.risingCount(),
                overview.fallingCount(),
                overview.unchangedCount(),
                overview.upperLimitCount(),
                overview.lowerLimitCount(),
                LocalDateTime.now(Zone.KST.zoneId()));
    }

    private void collectSectorPrice(Market market, LocalDateTime snapshotTime, Map<String, StockInfo> stockInfoCache) {
        if (sectorPriceSnapshotRepository.existsByMarketTypeAndSnapshotTime(market, snapshotTime)) {
            return;
        }
        sectorPriceSnapshotRepository.saveAll(fetchSectorPrices(market, snapshotTime, stockInfoCache));
    }

    private List<SectorPriceSnapshot> fetchSectorPrices(
            Market market, LocalDateTime snapshotTime, Map<String, StockInfo> stockInfoCache) {
        // 화면은 코스피·코스닥 주권만 쓰므로 ELW·ETF 등과 stock_info에 없는 신규 상장 종목은 저장하지 않는다
        List<KoreaQuoteSource.StockPrice> prices = koreaQuoteSources
                .get()
                .fetchMarketPrices(market, snapshotTime, stockCode -> {
                    StockInfo stockInfo = stockInfoCache.get(stockCode);
                    return stockInfo != null && StockMarketCode.isOrdinaryShare(stockInfo.getMarketCode());
                });
        return prices.stream()
                .map(price -> SectorPriceSnapshot.create(
                        market,
                        snapshotTime,
                        price.stockCode(),
                        price.exchangeType(),
                        price.stockName(),
                        price.currentPrice(),
                        price.changeValue(),
                        price.changeRate()))
                .toList();
    }
}
