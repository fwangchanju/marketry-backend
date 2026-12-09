package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.client.KiwoomApiClient;
import kr.co.marketry.domain.stock.client.KiwoomKoreaQuoteSource;
import kr.co.marketry.domain.stock.client.KoreaQuoteSources;
import kr.co.marketry.domain.stock.dto.SectorCurrentPriceRequest;
import kr.co.marketry.domain.stock.dto.SectorCurrentPriceResponse;
import kr.co.marketry.domain.stock.dto.SectorPriceListRequest;
import kr.co.marketry.domain.stock.dto.SectorPriceListResponse;
import kr.co.marketry.domain.stock.entity.SectorPriceSnapshot;
import kr.co.marketry.domain.stock.entity.StockInfo;
import kr.co.marketry.domain.stock.repository.MarketOverviewSnapshotRepository;
import kr.co.marketry.domain.stock.repository.SectorPriceSnapshotRepository;
import kr.co.marketry.domain.stock.service.SectorPriceCacheService;
import kr.co.marketry.domain.stock.service.StockInfoCacheService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

// transactionTemplate을 mock해 collectForMarket(실제 수집)이 돌지 않게 막고, 마켓 트랜잭션 직후의
// 캐시 적재(warmSectorPriceCache, 결정 5) 부분만 따로 검증한다.
class MarketSnapshotCollectorTest {

    @Configuration
    @EnableRetry
    static class RetryConfiguration {}

    private final KiwoomApiClient kiwoomApiClient = Mockito.mock(KiwoomApiClient.class);
    private final StockInfoCacheService stockInfoCacheService = Mockito.mock(StockInfoCacheService.class);
    private final MarketOverviewSnapshotRepository marketOverviewSnapshotRepository =
            Mockito.mock(MarketOverviewSnapshotRepository.class);
    private final SectorPriceSnapshotRepository sectorPriceSnapshotRepository =
            Mockito.mock(SectorPriceSnapshotRepository.class);
    private final SectorPriceCacheService sectorPriceCacheService = Mockito.mock(SectorPriceCacheService.class);
    // executeWithoutResult는 void라 stub 없이도 mock이 아무 것도 안 한다 — collectForMarket이 실행되지
    // 않으므로 kiwoomApiClient 등 나머지 mock은 스텁할 필요가 없다.
    private final TransactionTemplate transactionTemplate = Mockito.mock(TransactionTemplate.class);
    // 키움 연결 코드는 진짜를 쓰고 그 아래 키움 호출만 가짜로 둔다(출처 분리 전과 같은 응답으로 같은 저장값을 확인).
    private final MarketSnapshotCollector collector = new MarketSnapshotCollector(
            KoreaQuoteSources.of(new KiwoomKoreaQuoteSource(kiwoomApiClient)),
            stockInfoCacheService,
            marketOverviewSnapshotRepository,
            sectorPriceSnapshotRepository,
            sectorPriceCacheService,
            transactionTemplate);

    private AnnotationConfigApplicationContext retryContext() {
        var context = new AnnotationConfigApplicationContext();
        context.register(RetryConfiguration.class);
        context.registerBean(MarketSnapshotCollector.class, () -> collector);
        context.refresh();
        return context;
    }

    @Test
    void 수집이_실패하면_전체를_다시_시도한다() {
        when(stockInfoCacheService.getCache())
                .thenThrow(new IllegalStateException("일시 오류"))
                .thenReturn(Map.of());
        try (var context = retryContext()) {
            context.getBean(MarketSnapshotCollector.class).collect(LocalDateTime.of(2026, 10, 30, 10, 0));
        }
        verify(stockInfoCacheService, Mockito.times(2)).getCache();
        // 두 번째 시도에서 마켓마다 지수(ka20001)와 종목 가격(ka20002)을 따로 커밋한다(2026-12-04).
        verify(transactionTemplate, Mockito.times(2 * Market.values().length)).executeWithoutResult(any());
    }

    @Test
    void 수집이_계속_실패하면_다섯_번_시도하고_오류를_전달한다() {
        when(stockInfoCacheService.getCache()).thenThrow(new IllegalStateException("지속 오류"));
        try (var context = retryContext()) {
            assertThatThrownBy(() -> context.getBean(MarketSnapshotCollector.class)
                            .collect(LocalDateTime.of(2026, 10, 30, 10, 0)))
                    .isInstanceOf(IllegalStateException.class);
        }
        verify(stockInfoCacheService, Mockito.times(5)).getCache();
    }

    @Test
    @SuppressWarnings("unchecked")
    void 종목_가격_응답이_비면_전체_수집을_다섯_번_재시도하고_실패한다() {
        doAnswer(invocation -> {
                    Consumer<TransactionStatus> action = invocation.getArgument(0);
                    action.accept(null);
                    return null;
                })
                .when(transactionTemplate)
                .executeWithoutResult(any());
        when(stockInfoCacheService.getCache()).thenReturn(Map.of());
        var overview = new SectorCurrentPriceResponse(
                "0", "정상", "1000", "2", "10", "0.1", "0", "0", "0", "0", "0", "0", "1", "0", "0", "0", "0", "0",
                List.of());
        when(kiwoomApiClient.postForSnapshot(
                        any(SectorCurrentPriceRequest.class), eq(SectorCurrentPriceResponse.class)))
                .thenReturn(overview);
        when(kiwoomApiClient.postForSnapshot(any(SectorPriceListRequest.class), eq(SectorPriceListResponse.class)))
                .thenReturn(new SectorPriceListResponse("0", "정상", List.of()));

        try (var context = retryContext()) {
            assertThatThrownBy(() -> context.getBean(MarketSnapshotCollector.class)
                            .collect(LocalDateTime.of(2026, 10, 30, 10, 0)))
                    .isInstanceOf(BadRequestException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.KIWOOM_NO_DATA);
        }

        verify(kiwoomApiClient, Mockito.times(5))
                .postForSnapshot(any(SectorPriceListRequest.class), eq(SectorPriceListResponse.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 두번째_시장에서_실패해도_재시도할때_첫번째_시장_중복_저장을_건너뛴다() {
        doAnswer(invocation -> {
                    Consumer<TransactionStatus> action = invocation.getArgument(0);
                    action.accept(null);
                    return null;
                })
                .when(transactionTemplate)
                .executeWithoutResult(any());
        StockInfo kospiStock = StockInfo.create(
                "005930", "삼성전자", Market.KOSPI, "0", 1L, 6_000_000_000L, BigDecimal.valueOf(70_000), false);
        StockInfo kosdaqStock = StockInfo.create(
                "035720", "카카오", Market.KOSDAQ, "0", 1L, 400_000_000L, BigDecimal.valueOf(50_000), false);
        when(stockInfoCacheService.getCache()).thenReturn(Map.of("005930", kospiStock, "035720", kosdaqStock));
        var overview = new SectorCurrentPriceResponse(
                "0", "정상", "1000", "2", "10", "0.1", "0", "0", "0", "0", "0", "0", "1", "0", "0", "0", "0", "0",
                List.of());
        when(kiwoomApiClient.postForSnapshot(
                        any(SectorCurrentPriceRequest.class), eq(SectorCurrentPriceResponse.class)))
                .thenReturn(overview)
                .thenThrow(new IllegalStateException("두번째 시장 실패"))
                .thenReturn(overview, overview);
        when(kiwoomApiClient.postForSnapshot(any(SectorPriceListRequest.class), eq(SectorPriceListResponse.class)))
                .thenReturn(new SectorPriceListResponse(
                        "0",
                        "정상",
                        List.of(new SectorPriceListResponse.StockItem(
                                "005930_AL", "삼성전자", "70100", "2", "100", "0.14"))))
                .thenReturn(new SectorPriceListResponse(
                        "0",
                        "정상",
                        List.of(new SectorPriceListResponse.StockItem(
                                "035720_AL", "카카오", "50000", "2", "100", "0.20"))));
        var time = LocalDateTime.of(2026, 10, 30, 10, 0);
        when(marketOverviewSnapshotRepository.existsByMarketTypeAndSnapshotTime(Market.KOSPI, time))
                .thenReturn(false, true);
        when(sectorPriceSnapshotRepository.existsByMarketTypeAndSnapshotTime(Market.KOSPI, time))
                .thenReturn(false, true);
        try (var context = retryContext()) {
            context.getBean(MarketSnapshotCollector.class).collect(time);
        }
        verify(marketOverviewSnapshotRepository, Mockito.times(2)).save(any());
        verify(kiwoomApiClient, Mockito.times(3))
                .postForSnapshot(any(SectorCurrentPriceRequest.class), eq(SectorCurrentPriceResponse.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 지수_현재가가_실패해도_종목_가격은_저장하고_실패를_전달한다() {
        // 2026-12-01 키움이 ka20001에만 내부 오류([1631])를 반복해 지도 칸까지 비었다.
        doAnswer(invocation -> {
                    Consumer<TransactionStatus> action = invocation.getArgument(0);
                    action.accept(null);
                    return null;
                })
                .when(transactionTemplate)
                .executeWithoutResult(any());
        StockInfo kospiStock = StockInfo.create(
                "005930", "삼성전자", Market.KOSPI, "0", 1L, 6_000_000_000L, BigDecimal.valueOf(70_000), false);
        StockInfo kosdaqStock = StockInfo.create(
                "035720", "카카오", Market.KOSDAQ, "0", 1L, 400_000_000L, BigDecimal.valueOf(50_000), false);
        when(stockInfoCacheService.getCache()).thenReturn(Map.of("005930", kospiStock, "035720", kosdaqStock));
        when(kiwoomApiClient.postForSnapshot(
                        any(SectorCurrentPriceRequest.class), eq(SectorCurrentPriceResponse.class)))
                .thenThrow(new BadRequestException(ErrorCode.KIWOOM_ERROR_RESPONSE, "ka20001"));
        when(kiwoomApiClient.postForSnapshot(any(SectorPriceListRequest.class), eq(SectorPriceListResponse.class)))
                .thenReturn(new SectorPriceListResponse(
                        "0",
                        "정상",
                        List.of(new SectorPriceListResponse.StockItem(
                                "005930_AL", "삼성전자", "70100", "2", "100", "0.14"))))
                .thenReturn(new SectorPriceListResponse(
                        "0",
                        "정상",
                        List.of(new SectorPriceListResponse.StockItem(
                                "035720_AL", "카카오", "50000", "2", "100", "0.20"))));

        assertThatThrownBy(() -> collector.collect(LocalDateTime.of(2026, 12, 1, 15, 10)))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.KIWOOM_ERROR_RESPONSE);

        verify(kiwoomApiClient, Mockito.times(Market.values().length))
                .postForSnapshot(any(SectorPriceListRequest.class), eq(SectorPriceListResponse.class));
        verify(sectorPriceSnapshotRepository, Mockito.times(Market.values().length))
                .saveAll(any());
    }

    @Test
    void collect_마켓별_트랜잭션_직후_그_마켓의_가격_캐시를_적재한다() {
        LocalDateTime snapshotTime = LocalDateTime.of(2026, 7, 31, 10, 0);
        when(sectorPriceCacheService.getCache(any(Market.class), any(LocalDateTime.class)))
                .thenReturn(Map.of());

        collector.collect(snapshotTime);

        verify(sectorPriceCacheService).getCache(Market.KOSPI, snapshotTime);
        verify(sectorPriceCacheService).getCache(Market.KOSDAQ, snapshotTime);
    }

    // 5-6 — 캐시 적재는 성능 최적화지 정확성 조건이 아니다. 적재가 실패해도 collect() 자체는 예외
    // 없이 끝나야 한다(호출부 CollectionScheduler가 적재 실패로 escalate하면 안 된다).
    @Test
    void collect_캐시_적재가_실패해도_수집_자체는_예외_없이_끝난다() {
        LocalDateTime snapshotTime = LocalDateTime.of(2026, 7, 31, 10, 0);
        doThrow(new RuntimeException("cache warm failed"))
                .when(sectorPriceCacheService)
                .getCache(any(Market.class), any(LocalDateTime.class));

        assertThatCode(() -> collector.collect(snapshotTime)).doesNotThrowAnyException();
    }

    // 한 마켓의 적재만 실패해도 나머지 마켓은 적재를 계속 시도해야 한다 — 마켓 하나 실패로 그 tick
    // 전체의 적재를 포기하면 안 된다.
    @Test
    void collect_한_마켓의_캐시_적재가_실패해도_다른_마켓_적재는_계속된다() {
        LocalDateTime snapshotTime = LocalDateTime.of(2026, 7, 31, 10, 0);
        doThrow(new RuntimeException("cache warm failed"))
                .when(sectorPriceCacheService)
                .getCache(Market.KOSPI, snapshotTime);
        when(sectorPriceCacheService.getCache(Market.KOSDAQ, snapshotTime)).thenReturn(Map.of());

        collector.collect(snapshotTime);

        verify(sectorPriceCacheService).getCache(Market.KOSPI, snapshotTime);
        verify(sectorPriceCacheService).getCache(Market.KOSDAQ, snapshotTime);
    }

    // 결정 1 — 저장 필터: stockInfoCache 조회 키는 접미사를 뗀 코드다. 접미사 있는 코드("005930_AL")를
    // 그대로 넣어서 조회 키 실수를 잡는다. 주권 + ETF(marketCode="8") + 캐시에 없는 종목을 섞고
    // saveAll에 주권만 넘어가는지 확인한다.
    @Test
    @SuppressWarnings("unchecked") // ArgumentCaptor.forClass(List.class)가 raw List를 요구한다
    void collect_저장할_때_stockInfoCache에서_주권만_거른다() {
        LocalDateTime snapshotTime = LocalDateTime.of(2026, 7, 31, 10, 0);

        // executeWithoutResult가 콜백을 실제로 실행하게 함 — collectForMarket이 돌아야 저장 필터를 검증할 수 있다.
        doAnswer(invocation -> {
                    Consumer<TransactionStatus> action = invocation.getArgument(0);
                    action.accept(null);
                    return null;
                })
                .when(transactionTemplate)
                .executeWithoutResult(any());

        StockInfo ordinaryShare = StockInfo.create(
                "005930", "삼성전자", Market.KOSPI, "0", 1L, 6_000_000_000L, BigDecimal.valueOf(70_000), false);
        StockInfo etf = StockInfo.create(
                "069500", "KODEX 200", Market.KOSPI, "8", null, 100_000_000L, BigDecimal.valueOf(30_000), false);
        Map<String, StockInfo> stockInfoCache = Map.of("005930", ordinaryShare, "069500", etf);
        when(stockInfoCacheService.getCache()).thenReturn(stockInfoCache);

        SectorPriceListResponse.StockItem ordinaryItem =
                new SectorPriceListResponse.StockItem("005930_AL", "삼성전자", "70100", "2", "100", "0.14");
        SectorPriceListResponse.StockItem etfItem =
                new SectorPriceListResponse.StockItem("069500_AL", "KODEX 200", "30100", "2", "100", "0.33");
        SectorPriceListResponse.StockItem unknownItem =
                new SectorPriceListResponse.StockItem("900110_AL", "미확인종목", "1000", "2", "10", "1.0");
        var sectorPriceListResponse =
                new SectorPriceListResponse("0", "정상", List.of(ordinaryItem, etfItem, unknownItem));
        when(kiwoomApiClient.postForSnapshot(any(SectorPriceListRequest.class), eq(SectorPriceListResponse.class)))
                .thenReturn(sectorPriceListResponse);

        var sectorCurrentPriceResponse = new SectorCurrentPriceResponse(
                "0", "정상", "1000", "2", "10", "0.1", "0", "0", "0", "0", "0", "0", "1", "0", "0", "0", "0", "0",
                List.of());
        when(kiwoomApiClient.postForSnapshot(
                        any(SectorCurrentPriceRequest.class), eq(SectorCurrentPriceResponse.class)))
                .thenReturn(sectorCurrentPriceResponse);

        collector.collect(snapshotTime);

        ArgumentCaptor<List<SectorPriceSnapshot>> captor = ArgumentCaptor.forClass(List.class);
        verify(sectorPriceSnapshotRepository, Mockito.times(2)).saveAll(captor.capture());

        for (List<SectorPriceSnapshot> saved : captor.getAllValues()) {
            assertThat(saved).hasSize(1);
            assertThat(saved.get(0).getStockCode()).isEqualTo("005930");
        }
    }
}
