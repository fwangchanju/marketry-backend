package kr.co.marketry.domain.view.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.mine.entity.MineSector;
import kr.co.marketry.domain.mine.entity.MineSnapshot;
import kr.co.marketry.domain.mine.entity.MineStockAlias;
import kr.co.marketry.domain.mine.entity.MineStockSector;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.ProtectedSector;
import kr.co.marketry.domain.mine.repository.MineSectorRepository;
import kr.co.marketry.domain.mine.repository.MineSnapshotRepository;
import kr.co.marketry.domain.mine.repository.MineStockAliasRepository;
import kr.co.marketry.domain.mine.repository.MineStockSectorRepository;
import kr.co.marketry.domain.mine.service.SectorTierAggregationService;
import kr.co.marketry.domain.notification.properties.MarketryProperties;
import kr.co.marketry.domain.setting.dto.MarketValueTierItem;
import kr.co.marketry.domain.setting.entity.MarketValueTierThreshold;
import kr.co.marketry.domain.setting.service.MarketValueTierThresholdService;
import kr.co.marketry.domain.stock.entity.MarketOverviewSnapshot;
import kr.co.marketry.domain.stock.entity.StockInfo;
import kr.co.marketry.domain.stock.repository.MarketOverviewSnapshotRepository;
import kr.co.marketry.domain.stock.service.CalendarDayTimes;
import kr.co.marketry.domain.stock.service.ClosingPriceReader;
import kr.co.marketry.domain.stock.service.ClosingPrices;
import kr.co.marketry.domain.stock.service.MarketCalendarTimeService;
import kr.co.marketry.domain.stock.service.SectorPriceCacheService;
import kr.co.marketry.domain.stock.service.SectorPriceCacheService.CachedStockPrice;
import kr.co.marketry.domain.stock.service.SectorPriceSnapshotService;
import kr.co.marketry.domain.stock.service.StockIndustryNameResolver;
import kr.co.marketry.domain.stock.service.StockInfoCacheService;
import kr.co.marketry.domain.stock.service.StockTradingSuspensionService;
import kr.co.marketry.domain.view.dto.HeatmapItem;
import kr.co.marketry.domain.view.dto.HeatmapResponse;
import kr.co.marketry.domain.view.dto.HeatmapSectorNode;
import kr.co.marketry.domain.view.dto.HeatmapSnapshotDay;
import kr.co.marketry.domain.view.dto.MarketOverviewItem;
import kr.co.marketry.domain.view.dto.MonthCloseSector;
import kr.co.marketry.domain.view.dto.MonthCloseStock;
import kr.co.marketry.domain.view.dto.MonthCloses;
import kr.co.marketry.domain.view.dto.SectorTierBreakdown;
import kr.co.marketry.domain.view.dto.SnapshotAverages;
import kr.co.marketry.domain.view.dto.StockCatalogItem;
import kr.co.marketry.domain.view.dto.TopSectorItem;
import kr.co.marketry.domain.view.dto.TradingDayGapResponse;
import kr.co.marketry.domain.view.enums.AverageMode;
import kr.co.marketry.domain.view.enums.ChangeRateMode;
import kr.co.marketry.domain.view.enums.MarketQuery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HeatmapQueryService {

    private static final String UNSECTORED = "미분류";
    private static final long NO_PARENT_KEY = 0L;
    /** 거래소 히트맵은 어드민이 구성한 섹터 트리를 안 쓰므로 exclude 판정 대상 자체가 아님 — id는 관례상 0 고정 */
    private static final Long NO_SECTOR_ID = 0L;

    private final StockInfoCacheService stockInfoCacheService;
    private final SectorPriceSnapshotService sectorPriceSnapshotService;
    private final SectorPriceCacheService sectorPriceCacheService;
    private final MineSectorRepository mineSectorRepository;
    private final MineStockSectorRepository mineStockSectorRepository;
    private final MineStockAliasRepository mineStockAliasRepository;
    private final MineSnapshotRepository mineSnapshotRepository;
    private final SectorTierAggregationService sectorTierAggregationService;
    private final MarketValueTierThresholdService marketValueTierThresholdService;
    private final MarketOverviewSnapshotRepository marketOverviewSnapshotRepository;
    private final StockIndustryNameResolver stockIndustryNameResolver;
    private final MarketryProperties marketryProperties;
    private final ClosingPriceReader closingPriceReader;
    private final MarketCalendarTimeService marketCalendarTimeService;
    private final StockTradingSuspensionService stockTradingSuspensionService;

    /** 회원과 무관한 종목 공통 정보(시장·NXT 거래 가능 여부·거래소 업종명). 읽기 전용 시트가 로그인 없이도 쓴다. */
    public List<StockCatalogItem> getStockCatalog() {
        List<StockInfo> activeStocks = stockInfoCacheService.getCache().values().stream()
                .filter(StockInfo::isActiveAndOrdinary)
                .toList();
        Map<String, String> industryNameByStockCode = stockIndustryNameResolver.resolve(activeStocks);
        return activeStocks.stream()
                .map(stock -> new StockCatalogItem(
                        stock.getStockCode(),
                        stock.getMarketType(),
                        stock.isNxtEnabled(),
                        industryNameByStockCode.get(stock.getStockCode())))
                .toList();
    }

    /** 거래소 히트맵: stock_info 섹터 그대로(override 없이) 기준, 자식 없는 1뎁스 노드로 감싸서 반환
     * (getMineHeatmap과 응답 모양 통일). snapshotTime이 없으면 최신, 있으면 그 시각 그대로(결정 4). */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getDefaultHeatmap(MarketQuery marketQuery, LocalDateTime snapshotTime) {
        return getDefaultHeatmap(marketQuery, snapshotTime, false);
    }

    /** nxtOnly면 NXT 거래 가능 종목만 담는다. 업종 분류와 가격은 그대로다(가격은 KRX·NXT 통합 가격). */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getDefaultHeatmap(MarketQuery marketQuery, LocalDateTime snapshotTime, boolean nxtOnly) {
        return getDefaultHeatmap(marketQuery, snapshotTime, nxtOnly, ChangeRateMode.DAILY);
    }

    /** basis가 AFTER_HOURS면 등락률을 그날 정규장 종가 대비로 계산해서 담는다(적용 조건은 {@link #findAfterHoursPrices}). */
    // 달력 조회가 REQUIRES_NEW이므로 지도 전체에서 연결을 점유한 채 두 번째 연결을 기다리지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getDefaultHeatmap(
            MarketQuery marketQuery, LocalDateTime snapshotTime, boolean nxtOnly, ChangeRateMode basis) {
        return getDefaultHeatmap(marketQuery, snapshotTime, nxtOnly, basis, false);
    }

    /** includeSuspended면 연속 5거래일 정지로 지도·평균에서 빼는 종목도 담는다 — 업종 표가 전체 종목 수와 맞도록 쓴다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getDefaultHeatmap(
            MarketQuery marketQuery,
            LocalDateTime snapshotTime,
            boolean nxtOnly,
            ChangeRateMode basis,
            boolean includeSuspended) {
        List<Market> markets = marketQuery.toMarkets();
        return resolveSnapshotTime(markets, snapshotTime, basis)
                .map(resolvedSnapshotTime ->
                        buildDefaultHeatmap(markets, resolvedSnapshotTime, nxtOnly, basis, includeSuspended))
                .orElseGet(HeatmapResponse::empty);
    }

    private HeatmapResponse buildDefaultHeatmap(
            List<Market> markets,
            LocalDateTime latestSnapshotTime,
            boolean nxtOnly,
            ChangeRateMode basis,
            boolean includeSuspended) {
        List<StockInfo> candidates = filterCandidates(markets, latestSnapshotTime, includeSuspended).stream()
                .filter(stockInfo -> !nxtOnly || stockInfo.isNxtEnabled())
                .toList();
        Map<String, CachedStockPrice> priceMap = findPrices(markets, latestSnapshotTime, basis);
        List<MarketValueTierThreshold> sortedTiers = marketValueTierThresholdService.findDefaultSortedAscending();
        Map<String, String> industryNameByStockCode = stockIndustryNameResolver.resolve(candidates);
        // 정지 종목을 포함해 달라고 한 표 요청에서는 연속 5거래일 정지 종목을 "거래 정지"로 묶는다(재개되면 다음 조회부터 원래 업종).
        Set<String> suspendedStockCodes = includeSuspended
                ? stockTradingSuspensionService.findExcludedStockCodes(latestSnapshotTime.toLocalDate())
                : Set.of();

        Map<String, List<HeatmapItem>> grouped = candidates.stream()
                .filter(stockInfo -> priceMap.containsKey(stockInfo.getStockCode()))
                .collect(Collectors.groupingBy(
                        stockInfo -> suspendedStockCodes.contains(stockInfo.getStockCode())
                                ? ProtectedSector.SUSPENDED.getSectorName()
                                : normalizeSectorName(industryNameByStockCode.get(stockInfo.getStockCode())),
                        Collectors.mapping(
                                stockInfo ->
                                        toHeatmapItem(stockInfo, priceMap.get(stockInfo.getStockCode()), sortedTiers),
                                Collectors.toList())));

        List<HeatmapSectorNode> nodes = grouped.entrySet().stream()
                .map(entry -> {
                    List<HeatmapItem> items = entry.getValue();
                    BigDecimal totalMarketValue =
                            items.stream().map(HeatmapItem::totalMarketValue).reduce(BigDecimal.ZERO, BigDecimal::add);
                    return HeatmapSectorNode.leaf(NO_SECTOR_ID, entry.getKey(), totalMarketValue, items);
                })
                .toList();

        return new HeatmapResponse(
                latestSnapshotTime,
                nodes,
                findSingleMarketOverview(markets, latestSnapshotTime),
                findExchangeClassificationUpdatedAt(),
                marketCalendarTimeService
                        .resolve(latestSnapshotTime.toLocalDate())
                        .closingWindowEnd(),
                includeSuspended ? 0 : countSuspendedStocks(markets, latestSnapshotTime, nxtOnly, basis));
    }

    /** 내 기준 히트맵: 사용자가 구성한 섹터 트리에 배정된 종목만 반환한다.
     * snapshotTime이 없으면 최신, 있으면 그 시각 그대로(결정 4). */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getMineHeatmap(MarketQuery marketQuery, LocalDateTime snapshotTime) {
        return getMineHeatmap(marketQuery, snapshotTime, false);
    }

    /** nxtOnly면 내 기준 트리에서 NXT 거래 가능 종목만 남긴다. 분류와 가격(KRX·NXT 통합 가격)은 그대로다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getMineHeatmap(MarketQuery marketQuery, LocalDateTime snapshotTime, boolean nxtOnly) {
        return getMineHeatmap(marketQuery, snapshotTime, nxtOnly, ChangeRateMode.DAILY);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getMineHeatmap(
            MarketQuery marketQuery, LocalDateTime snapshotTime, boolean nxtOnly, ChangeRateMode basis) {
        return getMineHeatmap(marketQuery, snapshotTime, nxtOnly, basis, false);
    }

    /** includeSuspended면 연속 5거래일 정지로 지도·평균에서 빼는 종목도 담는다 — 업종 표가 전체 종목 수와 맞도록 쓴다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getMineHeatmap(
            MarketQuery marketQuery,
            LocalDateTime snapshotTime,
            boolean nxtOnly,
            ChangeRateMode basis,
            boolean includeSuspended) {
        return getUserHeatmap(marketQuery, snapshotTime, nxtOnly, basis, CurrentUser.requireId(), includeSuspended);
    }

    /** MARKETRY: 운영자가 올린 고정본(발행 사용자)의 분류 기준 — 로그인 없이 누구나 읽는다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getPublishedHeatmap(
            MarketQuery marketQuery, LocalDateTime snapshotTime, boolean nxtOnly, ChangeRateMode basis) {
        return getPublishedHeatmap(marketQuery, snapshotTime, nxtOnly, basis, false);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public HeatmapResponse getPublishedHeatmap(
            MarketQuery marketQuery,
            LocalDateTime snapshotTime,
            boolean nxtOnly,
            ChangeRateMode basis,
            boolean includeSuspended) {
        return getUserHeatmap(
                marketQuery, snapshotTime, nxtOnly, basis, marketryProperties.publishedUserId(), includeSuspended);
    }

    /** 비즈니스 로직: dataUserId의 분류 데이터로 대·중·소분류 히트맵을 만든다. */
    private HeatmapResponse getUserHeatmap(
            MarketQuery marketQuery,
            LocalDateTime snapshotTime,
            boolean nxtOnly,
            ChangeRateMode basis,
            Long dataUserId,
            boolean includeSuspended) {
        List<Market> markets = marketQuery.toMarkets();
        return resolveSnapshotTime(markets, snapshotTime, basis)
                .map(resolvedSnapshotTime ->
                        buildMineHeatmap(markets, resolvedSnapshotTime, dataUserId, nxtOnly, basis, includeSuspended))
                .orElseGet(HeatmapResponse::empty);
    }

    /** from(포함하지 않음)부터 to(포함)까지의 거래일 수. 거래일은 시장 시간표(휴장일·주말 제외)로 센다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TradingDayGapResponse getTradingDayGap(LocalDate from, LocalDate to) {
        return new TradingDayGapResponse(marketCalendarTimeService.countTradingDays(from, to));
    }

    /** 달력에서 고를 수 있는 날짜 — 그 달의 거래일 중 종가 데이터(KRX)나 현재가 데이터의 종가가 있는 날과 그 시각. 시각을 snapshotTime으로 넘기면 그날 종가 지도를 받는다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<HeatmapSnapshotDay> getClosingSnapshotDays(MarketQuery marketQuery, YearMonth month) {
        return sectorPriceSnapshotService.findClosingSnapshotTimes(marketQuery.toMarkets(), month).entrySet().stream()
                .map(entry -> new HeatmapSnapshotDay(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * 한국 CALENDAR·TREND가 쓰는 한 달의 MARKETRY 종가. 날짜마다 getPublishedHeatmap을 부른 것과 값이 같다. 오늘은 장중에 바뀌므로
     * 담지 않는다 — 화면이 최신 지도로 채운다.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MonthCloses getPublishedMonthCloses(YearMonth month) {
        return getPublishedMonthCloses(month, KstClock.now().toLocalDate());
    }

    MonthCloses getPublishedMonthCloses(YearMonth month, LocalDate today) {
        List<Market> markets = MarketQuery.ALL_STOCK.toMarkets();
        List<HeatmapSnapshotDay> days = getClosingSnapshotDays(MarketQuery.ALL_STOCK, month).stream()
                .filter(day -> day.date().isBefore(today))
                .filter(day -> resolveSnapshotTime(markets, day.snapshotTime(), ChangeRateMode.DAILY)
                        .isPresent())
                .toList();
        Long userId = marketryProperties.publishedUserId();
        Map<String, MineStockSector> stockSectorMap = findStockSectorMap(userId);
        List<MarketValueTierThreshold> sortedTiers = marketValueTierThresholdService.findAllSortedAscending(userId);
        List<Map<String, HeatmapItem>> itemsByDay = days.stream()
                .map(day -> findItemByStockCode(markets, day.snapshotTime(), stockSectorMap, sortedTiers))
                .toList();

        Map<Long, List<MonthCloseStock>> stocksBySectorId = stockInfoCacheService.getCache().values().stream()
                .filter(stockInfo -> itemsByDay.stream().anyMatch(items -> items.containsKey(stockInfo.getStockCode())))
                .collect(Collectors.groupingBy(
                        stockInfo ->
                                stockSectorMap.get(stockInfo.getStockCode()).getSectorId(),
                        Collectors.mapping(
                                stockInfo -> toMonthCloseStock(stockInfo, itemsByDay), Collectors.toList())));
        Map<Long, List<MineSector>> childrenByParentId = findChildrenByParentId(userId);
        return new MonthCloses(
                days,
                childrenByParentId.getOrDefault(NO_PARENT_KEY, List.of()).stream()
                        .map(sector -> toMonthCloseSector(sector, childrenByParentId, stocksBySectorId))
                        .toList());
    }

    private Map<String, HeatmapItem> findItemByStockCode(
            List<Market> markets,
            LocalDateTime snapshotTime,
            Map<String, MineStockSector> stockSectorMap,
            List<MarketValueTierThreshold> sortedTiers) {
        Map<String, CachedStockPrice> priceMap = findPrices(markets, snapshotTime, ChangeRateMode.DAILY);
        return filterCandidates(markets, snapshotTime, false).stream()
                .filter(stockInfo -> stockSectorMap.containsKey(stockInfo.getStockCode()))
                .filter(stockInfo -> priceMap.containsKey(stockInfo.getStockCode()))
                .collect(Collectors.toMap(
                        StockInfo::getStockCode,
                        stockInfo -> toHeatmapItem(stockInfo, priceMap.get(stockInfo.getStockCode()), sortedTiers)));
    }

    private MonthCloseStock toMonthCloseStock(StockInfo stockInfo, List<Map<String, HeatmapItem>> itemsByDay) {
        List<BigDecimal> currentPrices = new ArrayList<>();
        List<BigDecimal> changeRates = new ArrayList<>();
        List<BigDecimal> totalMarketValues = new ArrayList<>();
        for (Map<String, HeatmapItem> items : itemsByDay) {
            HeatmapItem item = items.get(stockInfo.getStockCode());
            currentPrices.add(item == null ? null : item.currentPrice());
            changeRates.add(item == null ? null : item.changeRate());
            totalMarketValues.add(item == null ? null : item.totalMarketValue());
        }
        return new MonthCloseStock(
                stockInfo.getStockCode(), stockInfo.getStockName(), currentPrices, changeRates, totalMarketValues);
    }

    private MonthCloseSector toMonthCloseSector(
            MineSector sector,
            Map<Long, List<MineSector>> childrenByParentId,
            Map<Long, List<MonthCloseStock>> stocksBySectorId) {
        return new MonthCloseSector(
                sector.getId(),
                sector.getName(),
                sector.isExcluded(),
                sector.getStableKey().toString(),
                childrenByParentId.getOrDefault(sector.getId(), List.of()).stream()
                        .map(child -> toMonthCloseSector(child, childrenByParentId, stocksBySectorId))
                        .toList(),
                stocksBySectorId.getOrDefault(sector.getId(), List.of()));
    }

    /** snapshotTime이 없으면 지금처럼 markets 전부가 공통으로 가진 최신 시각을 쓴다(그 정의상 이미
     * 전부에 있는 시각이다). 있으면 그 시각을 그대로 쓰되, markets 전부에 정확히 그 시각이 있을 때만
     * 유효하다 — 하나라도 없으면 빈 응답이다. 가까운 시각으로 대체하지 않는다(결정 4). */
    private Optional<LocalDateTime> resolveSnapshotTime(
            List<Market> markets, LocalDateTime snapshotTime, ChangeRateMode basis) {
        if (snapshotTime == null) {
            return sectorPriceSnapshotService.findLatestCommonSnapshotTime(markets);
        }
        // 종가 조회는 현재가 스냅샷이 없어도 공식 종가 데이터로 그릴 수 있다.
        if (isOfficialCloseSnapshot(snapshotTime, basis)) {
            return Optional.of(snapshotTime);
        }
        boolean allMarketsHaveSnapshot =
                markets.stream().allMatch(market -> sectorPriceSnapshotService.existsSnapshot(market, snapshotTime));
        return allMarketsHaveSnapshot ? Optional.of(snapshotTime) : Optional.empty();
    }

    /**
     * 정기 발송 캡션용 그룹 순위 — 요청한 마켓의 그룹별 원시 합계를 먼저 합친 뒤 한 번만 평균을 낸 등락률(now, %)이 높은 순이고 개수를
     * 자르지 않는다(이미 나뉜 평균끼리 다시 평균내면 틀린다). 캡션이 맨 위(상위)와 맨 아래(하위)를 고르는 데 쓴다.
     *
     * <p>캡션 전용이다. 이 결과로 "어느 마켓을 캡처할지"를 정하면 안 된다 — 그 시각 가격 행이 통째로 없거나 요청 마켓 중 하나라도 합산이
     * 비면 빈 목록을 돌려주지만, 지도는 나머지 마켓만으로도 그려진다. 호출부가 캡션을 붙일지 말지 판단한다.
     */
    public List<TopSectorItem> getMergedSectorRanking(
            MarketQuery marketQuery, LocalDateTime snapshotTime, AverageMode averageMode, boolean sectorFilter) {
        return getMergedSectorRanking(marketQuery, snapshotTime, averageMode, sectorFilter, false);
    }

    /** nxtOnly는 NXT 단독 시간대에 화면이 NXT 거래 종목만 보여 주는 것과 같은 기준이다. */
    public List<TopSectorItem> getMergedSectorRanking(
            MarketQuery marketQuery,
            LocalDateTime snapshotTime,
            AverageMode averageMode,
            boolean sectorFilter,
            boolean nxtOnly) {
        List<Market> markets = marketQuery.toMarkets();
        // 화면은 제외한 업종(하위 업종 포함)의 종목을 평균에서 뺀다. 순위도 같은 기준이어야 이미지와 캡션 숫자가 맞아서, 켜져 있으면 트리에서 먼저 뺀다.
        List<Map<Long, List<SectorTierBreakdown>>> breakdownsByMarket = markets.stream()
                .map(market -> getMineHeatmapTree(market, snapshotTime, nxtOnly))
                .map(tree -> sectorFilter ? withoutExcludedSectors(tree) : tree)
                .map(sectorTierAggregationService::aggregateBySector)
                .toList();
        // 결정 2 — 요청한 마켓 중 하나라도 합산 결과가 비면 빈 목록을 돌려준다. 한 마켓만 수집에
        // 실패해도 나머지 마켓만으로 순위를 뽑으면, 지도 이미지는 markets 전체 기준인데 캡션은 일부
        // 마켓 기준이 되어 틀린 캡션이 조용히 나간다.
        if (breakdownsByMarket.stream().anyMatch(Map::isEmpty)) {
            return List.of();
        }
        Map<Long, List<SectorTierBreakdown>> mergedBySectorId = breakdownsByMarket.stream()
                .flatMap(bySectorId -> bySectorId.entrySet().stream())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> {
                    List<SectorTierBreakdown> merged = new ArrayList<>(a);
                    merged.addAll(b);
                    return merged;
                }));

        Long userId = mineDataUserId();
        Map<Long, MineSector> sectorById = findSectorById(userId);
        Set<Long> excludedTierIds = excludedTierIds(userId);

        return mergedBySectorId.entrySet().stream()
                .filter(entry -> sectorById.containsKey(entry.getKey()))
                .filter(entry -> sectorById.get(entry.getKey()).getDepth() == 0)
                .map(entry -> toTopSectorItemByChangeRate(
                        sectorById.get(entry.getKey()).getName(), entry.getValue(), excludedTierIds, averageMode))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(TopSectorItem::changeRate).reversed())
                .toList();
    }

    private List<HeatmapSectorNode> withoutExcludedSectors(List<HeatmapSectorNode> nodes) {
        return nodes.stream()
                .filter(node -> !node.isExcluded())
                .map(node -> new HeatmapSectorNode(
                        node.sectorId(),
                        node.sectorName(),
                        node.isExcluded(),
                        node.totalMarketValue(),
                        withoutExcludedSectors(node.children()),
                        node.items(),
                        node.stableKey()))
                .toList();
    }

    private Map<Long, MineSector> findSectorById(Long userId) {
        return mineSectorRepository.findAllByUserIdAndMarket(userId, ClassificationMarket.KOREA).stream()
                .collect(Collectors.toMap(MineSector::getId, Function.identity()));
    }

    private Set<Long> excludedTierIds(Long userId) {
        return marketValueTierThresholdService.getValueTiers(userId).stream()
                .filter(MarketValueTierItem::isExcludedByDefault)
                .map(MarketValueTierItem::id)
                .collect(Collectors.toSet());
    }

    /** 등락률(now)의 평균 하나를 담는다. 평균 낼 종목이 없으면 null이라 순위에서 빠진다. */
    private TopSectorItem toTopSectorItemByChangeRate(
            String sectorName, List<SectorTierBreakdown> now, Set<Long> excludedTierIds, AverageMode averageMode) {
        BigDecimal avg = avgOf(now, excludedTierIds, averageMode);
        if (avg == null) {
            return null;
        }
        return new TopSectorItem(sectorName, avg);
    }

    private BigDecimal avgOf(List<SectorTierBreakdown> breakdowns, Set<Long> excludedTierIds, AverageMode averageMode) {
        List<SectorTierBreakdown> included = breakdowns.stream()
                .filter(breakdown -> !excludedTierIds.contains(breakdown.tierId()))
                .toList();
        if (included.isEmpty()) {
            return null;
        }
        SnapshotAverages averages = sectorTierAggregationService.combine(included);
        return switch (averageMode) {
            case WEIGHTED -> averages.weightedAvgChangeRate();
            case SIMPLE -> averages.simpleAvgChangeRate();
        };
    }

    /** markets가 정확히 하나일 때만 의미 있는 단일 지수 개요 — ALL_STOCK처럼 여럿이면 단일 값이 없어 null. */
    private MarketOverviewItem findSingleMarketOverview(List<Market> markets, LocalDateTime snapshotTime) {
        if (markets.size() != 1) {
            return null;
        }
        MarketOverviewSnapshot overview =
                findOverviewsBySnapshotTime(snapshotTime).get(markets.get(0));
        return overview == null ? null : MarketOverviewItem.from(overview);
    }

    private Map<Market, MarketOverviewSnapshot> findOverviewsBySnapshotTime(LocalDateTime snapshotTime) {
        return marketOverviewSnapshotRepository.findBySnapshotTime(snapshotTime).stream()
                .collect(Collectors.toMap(MarketOverviewSnapshot::getMarketType, Function.identity()));
    }

    /**
     * 텔레그램 순위 조회(getMergedSectorRanking)가 그 시각 섹터별 합산을 만들
     * 때 쓰는 원본 트리. 변화율 데코레이션은 필요 없어서(어차피 안 쓰임) buildSectorTree만 노출한다.
     * snapshotTime은 호출부가 이미 들고 있는 값을 그대로 받는다 — "최신 시각"을 다시 조회하면, 특정
     * market 수집이 실패했을 때 예전 시각 데이터를 지금 시각인 것처럼 섞어 쓰게 된다. 대신 정확히 이
     * snapshotTime에 데이터가 없으면 빈 트리를 반환해서 호출부가 알 수 있게 한다.
     * nxtOnly면 NXT 거래 가능 종목만 담는다 — NXT 단독 시간대에 화면이 보여 주는 종목 구성과 같다.
     */
    private List<HeatmapSectorNode> getMineHeatmapTree(Market market, LocalDateTime snapshotTime, boolean nxtOnly) {
        if (sectorPriceSnapshotService.notExistsSnapshot(market, snapshotTime)) {
            return List.of();
        }
        return buildSectorTree(List.of(market), snapshotTime, mineDataUserId(), nxtOnly, ChangeRateMode.DAILY, false);
    }

    private HeatmapResponse buildMineHeatmap(
            List<Market> markets,
            LocalDateTime latestSnapshotTime,
            Long userId,
            boolean nxtOnly,
            ChangeRateMode basis,
            boolean includeSuspended) {
        List<HeatmapSectorNode> tree =
                buildSectorTree(markets, latestSnapshotTime, userId, nxtOnly, basis, includeSuspended);
        return new HeatmapResponse(
                latestSnapshotTime,
                tree,
                findSingleMarketOverview(markets, latestSnapshotTime),
                findMineClassificationUpdatedAt(userId),
                marketCalendarTimeService
                        .resolve(latestSnapshotTime.toLocalDate())
                        .closingWindowEnd(),
                includeSuspended ? 0 : countSuspendedStocks(markets, latestSnapshotTime, nxtOnly, basis));
    }

    /**
     * 연속 5거래일 정지로 이 지도에서 뺀 종목 수 — 가격이 있는 활성 주권만, 조회 마켓·NXT 필터에 맞춰 센다.
     * 설정창 위쪽 종목 수의 분모를 정지 종목까지 더한 전체 종목 수와 맞추는 데 쓴다.
     */
    private int countSuspendedStocks(
            List<Market> markets, LocalDateTime snapshotTime, boolean nxtOnly, ChangeRateMode basis) {
        Set<String> suspendedStockCodes =
                stockTradingSuspensionService.findExcludedStockCodes(snapshotTime.toLocalDate());
        if (suspendedStockCodes.isEmpty()) {
            return 0;
        }
        Map<String, CachedStockPrice> priceMap = findPrices(markets, snapshotTime, basis);
        return (int) stockInfoCacheService.getCache().values().stream()
                .filter(stockInfo -> markets.contains(stockInfo.getMarketType()))
                .filter(StockInfo::isActiveAndOrdinary)
                .filter(stockInfo -> !nxtOnly || stockInfo.isNxtEnabled())
                .filter(stockInfo -> suspendedStockCodes.contains(stockInfo.getStockCode()))
                .filter(stockInfo -> priceMap.containsKey(stockInfo.getStockCode()))
                .count();
    }

    /** 조회 마켓·NXT 필터와 무관하게 거래소 분류 전체의 종목 정보 동기화 시각을 보여준다. */
    private LocalDateTime findExchangeClassificationUpdatedAt() {
        return stockInfoCacheService.getCache().values().stream()
                .filter(StockInfo::isActiveAndOrdinary)
                .map(StockInfo::getUpdatedAt)
                .max(LocalDateTime::compareTo)
                .orElse(null);
    }

    /**
     * 지도에 쓴 분류 데이터 주인(userId)의 분류 갱신 시각 — 내 기준이면 내가 마지막으로 고친 시각이다.
     * MARKETRY는 지금 올라가 있는 버전을 올린 시각이다. 이전 버전으로 되돌려도 그 버전을 올렸던 시각으로 돌아가야 해서,
     * 되돌릴 때 데이터가 새로 만들어지며 바뀌는 수정 시각 대신 버전의 생성 시각을 쓴다.
     */
    private LocalDateTime findMineClassificationUpdatedAt(Long userId) {
        if (userId.equals(marketryProperties.publishedUserId())) {
            LocalDateTime publishedAt = findLivePublishedVersionCreatedAt(userId);
            if (publishedAt != null) {
                return publishedAt;
            }
        }
        return findLatestMineDataUpdatedAt(userId);
    }

    private LocalDateTime findLivePublishedVersionCreatedAt(Long publishedUserId) {
        return mineSectorRepository
                .findFirstByUserIdAndMarketOrderByIdAsc(publishedUserId, ClassificationMarket.KOREA)
                .map(MineSector::getSnapshotId)
                .flatMap(snapshotId -> mineSnapshotRepository.findByIdAndUserIdAndMarket(
                        snapshotId, publishedUserId, ClassificationMarket.KOREA))
                .map(MineSnapshot::getCreatedAt)
                .orElse(null);
    }

    private LocalDateTime findLatestMineDataUpdatedAt(Long userId) {
        LocalDateTime assignmentUpdatedAt =
                mineStockSectorRepository.findLatestUpdatedAt(userId, ClassificationMarket.KOREA);
        LocalDateTime sectorUpdatedAt = mineSectorRepository.findLatestEditedAt(userId, ClassificationMarket.KOREA);
        if (assignmentUpdatedAt == null) {
            return sectorUpdatedAt;
        }
        if (sectorUpdatedAt == null || assignmentUpdatedAt.isAfter(sectorUpdatedAt)) {
            return assignmentUpdatedAt;
        }
        return sectorUpdatedAt;
    }

    private List<HeatmapSectorNode> buildSectorTree(
            List<Market> markets,
            LocalDateTime latestSnapshotTime,
            Long userId,
            boolean nxtOnly,
            ChangeRateMode basis,
            boolean includeSuspended) {
        List<StockInfo> candidates = filterCandidates(markets, latestSnapshotTime, includeSuspended).stream()
                .filter(stockInfo -> !nxtOnly || stockInfo.isNxtEnabled())
                .toList();
        Map<Long, List<MineSector>> childrenByParentId = findChildrenByParentId(userId);
        Map<String, MineStockSector> stockSectorMap = findStockSectorMap(userId);
        Map<String, String> aliasByStockCode = mineStockAliasRepository.findAllByIdUserId(userId).stream()
                .collect(Collectors.toMap(MineStockAlias::getStockCode, MineStockAlias::getAlias));
        Map<String, CachedStockPrice> priceMap = findPrices(markets, latestSnapshotTime, basis);
        List<MarketValueTierThreshold> sortedTiers = marketValueTierThresholdService.findAllSortedAscending(userId);

        Map<Long, List<HeatmapItem>> itemsBySectorId = candidates.stream()
                .filter(stockInfo -> stockSectorMap.containsKey(stockInfo.getStockCode()))
                .filter(stockInfo -> priceMap.containsKey(stockInfo.getStockCode()))
                .collect(Collectors.groupingBy(
                        stockInfo ->
                                stockSectorMap.get(stockInfo.getStockCode()).getSectorId(),
                        Collectors.mapping(
                                stockInfo -> toHeatmapItem(
                                        stockInfo,
                                        priceMap.get(stockInfo.getStockCode()),
                                        aliasByStockCode.get(stockInfo.getStockCode()),
                                        sortedTiers),
                                Collectors.toList())));

        return childrenByParentId.getOrDefault(NO_PARENT_KEY, List.of()).stream()
                .map(sector -> toSectorNode(sector, childrenByParentId, itemsBySectorId))
                .toList();
    }

    private Map<Long, List<MineSector>> findChildrenByParentId(Long userId) {
        Map<Long, List<MineSector>> childrenByParentId = new HashMap<>();
        for (MineSector sector : mineSectorRepository.findAllByUserIdAndMarket(userId, ClassificationMarket.KOREA)) {
            Long parentKey = sector.hasNoParent() ? NO_PARENT_KEY : sector.getParentId();
            childrenByParentId
                    .computeIfAbsent(parentKey, key -> new ArrayList<>())
                    .add(sector);
        }
        return childrenByParentId;
    }

    private HeatmapSectorNode toSectorNode(
            MineSector sector,
            Map<Long, List<MineSector>> childrenByParentId,
            Map<Long, List<HeatmapItem>> itemsBySectorId) {
        List<HeatmapSectorNode> children = childrenByParentId.getOrDefault(sector.getId(), List.of()).stream()
                .map(child -> toSectorNode(child, childrenByParentId, itemsBySectorId))
                .toList();
        List<HeatmapItem> items = itemsBySectorId.getOrDefault(sector.getId(), List.of());
        BigDecimal itemsValue =
                items.stream().map(HeatmapItem::totalMarketValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal childrenValue =
                children.stream().map(HeatmapSectorNode::totalMarketValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new HeatmapSectorNode(
                sector.getId(),
                sector.getName(),
                sector.isExcluded(),
                itemsValue.add(childrenValue),
                children,
                items,
                sector.getStableKey().toString());
    }

    /**
     * 종목별 현재가·등락률·전일 종가. 종가 조회는 종가 데이터(stock_daily_price에 쌓는 키움 종가 요청 API 수집분)를 쓰고, 그 밖의
     * 시각은 현재가 데이터(sector_price_snapshot에 쌓는 키움 현재가 요청 API 수집분)를 쓴다.
     *
     * <ul>
     *   <li>종가 데이터가 있는 종가 조회는 현재가를 그날 종가, 전일 종가를 직전 거래일 종가로 두고 등락률을 둘로 계산한다. 가격이나 전일
     *       종가가 없거나 0 이하인 종목은 뺀다(0으로 나누지 않으며, 프런트가 제외 종목으로 다룬다).
     *   <li>없으면 현재가·등락률은 현재가 데이터 값을 그대로 쓴다. 전일 종가는 요청 날짜가 오늘일 때만 현재가 − 변동액을 쓴다. 이
     *       등락률은 키움이 병합·분할 같은 기업행위까지 반영해 계산한 값이라 전일 종가도 같은 출처여야 현재가·전일 종가·등락률이 어긋나지
     *       않는다(종가 데이터의 직전 거래일 종가는 기업행위 전 값일 수 있다, 에이비온 203400). 오늘이 아닌 날짜는 직전 거래일 종가
     *       데이터를 쓴다. 변동액으로 구하지 못한 종목은 직전 거래일 종가 데이터로, 그것도 없으면 종목 정보의 전일 종가로 대체한다.
     * </ul>
     *
     * <p>구간 조회의 종료일 지도는 전일 종가 칸을 쓰지 않는다는 프런트 가정 아래 호출을 구분하지 않고 날짜로만 나눈다.
     */
    private Map<String, CachedStockPrice> findPrices(
            List<Market> markets, LocalDateTime snapshotTime, ChangeRateMode basis) {
        LocalDate date = snapshotTime.toLocalDate();
        ClosingPrices previous = closingPriceReader.previousClosingPricesFor(date);
        if (isOfficialCloseSnapshot(snapshotTime, basis)) {
            return findOfficialClosePrices(date, snapshotTime, previous);
        }
        Map<String, CachedStockPrice> dailyPrices = findPriceByStockCode(markets, snapshotTime);
        // 시간외 기준이면 기준가 자리에 그날 종가가 들어 있다. 자정이 지났거나 휴장일이어도 직전 거래일 종가로 덮지 않는다.
        return findAfterHoursPrices(dailyPrices, snapshotTime, basis)
                .orElseGet(() -> withLastPrices(
                        dailyPrices, previous, date.equals(KstClock.now().toLocalDate())));
    }

    private boolean isOfficialCloseSnapshot(LocalDateTime snapshotTime, ChangeRateMode basis) {
        LocalDate date = snapshotTime.toLocalDate();
        if (basis == ChangeRateMode.AFTER_HOURS || closingPriceReader.hasOfficialClose(date) == false) {
            return false;
        }
        CalendarDayTimes times = marketCalendarTimeService.resolve(date);
        if (snapshotTime.isBefore(times.closingWindowStart()) || snapshotTime.isAfter(times.closingWindowEnd())) {
            return false;
        }
        return true;
    }

    private Map<String, CachedStockPrice> findOfficialClosePrices(
            LocalDate date, LocalDateTime snapshotTime, ClosingPrices previous) {
        Map<String, CachedStockPrice> closes = new HashMap<>();
        closingPriceReader
                .closingPricesFor(date, KstClock.now().toLocalDate())
                .priceByStockCode()
                .forEach((stockCode, close) ->
                        closes.put(stockCode, new CachedStockPrice(close, BigDecimal.ZERO, snapshotTime)));
        // 전일 대비로 구한 기준가가 있으면 그 값을 쓴다. 전날 종가와 나누면 분할일 등락률이 -98%처럼 나온다.
        Map<String, BigDecimal> basePrices = new HashMap<>(previous.priceByStockCode());
        basePrices.putAll(closingPriceReader.basePricesFor(date));
        ClosingPrices base = new ClosingPrices(previous.baseDate(), basePrices);
        // 전일 종가 대비 등락률 계산식과 기준가 없음·0 제외 규칙은 시간외 등락률과 같다.
        return withLastPrices(AfterHoursChangeRates.apply(closes, base), base, false);
    }

    /**
     * 전일 종가를 채운다. 현재가 데이터의 값(현재가 − 변동액)을 쓰는 경우(오늘 지도)는 그 값을 먼저 쓰고, 없거나 쓰지 않는 경우는
     * 직전 거래일 종가로 채운다. 둘 다 없으면 비워 두어 종목 정보의 전일 종가를 쓰게 한다.
     */
    private Map<String, CachedStockPrice> withLastPrices(
            Map<String, CachedStockPrice> priceMap, ClosingPrices previous, boolean useOwnLastPrice) {
        Map<String, CachedStockPrice> result = new HashMap<>(priceMap);
        result.replaceAll((stockCode, price) -> {
            if (useOwnLastPrice && price.lastPrice() != null) {
                return price;
            }
            BigDecimal previousClose = previous.priceByStockCode().get(stockCode);
            if (previousClose != null && previousClose.signum() > 0) {
                return price.withLastPrice(previousClose);
            }
            return price.withLastPrice(null);
        });
        return result;
    }

    /** 마켓별로 SectorPriceCacheService(결정 5)를 불러 합친다. 캐시 키가 (마켓, 시각) 하나 단위라 마켓이
     * 여럿이면 각각 불러야 한다. merge 함수 없는 toMap — findPriceByStockCode와 같다. 마켓 간에 종목코드가
     * 겹칠 수 없으므로(겹치면 데이터 오류) 조용히 덮어쓰지 않고 예외로 드러난다. */
    private Map<String, CachedStockPrice> findPriceByStockCode(List<Market> markets, LocalDateTime snapshotTime) {
        return markets.stream()
                .flatMap(market -> sectorPriceCacheService.getCache(market, snapshotTime).entrySet().stream())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * basis가 AFTER_HOURS면 종목 등락률을 그날 정규장 종가 대비로 바꾼다. 아래 경우에는 비워 돌려주어 키움 값을 그대로 쓰게 한다 —
     * 키움 값(change_rate)은 어느 경우에도 덮어쓰지 않는다.
     *
     * <ul>
     *   <li>기준이 DAILY
     *   <li>스냅샷이 해당 날짜의 종가 구간 종료 이전(장중에는 시간외 등락률이 없다)
     *   <li>그날 종가 윈도우가 통째로 비어 기준가가 없다(WARN) — 그날은 시간외 값을 포기한다
     * </ul>
     */
    private Optional<Map<String, CachedStockPrice>> findAfterHoursPrices(
            Map<String, CachedStockPrice> priceMap, LocalDateTime snapshotTime, ChangeRateMode basis) {
        if (basis != ChangeRateMode.AFTER_HOURS) {
            return Optional.empty();
        }
        CalendarDayTimes times = marketCalendarTimeService.resolve(snapshotTime.toLocalDate());
        if (times.holiday() || snapshotTime.isBefore(times.closingWindowEnd())) {
            return Optional.empty();
        }
        ClosingPrices closing = closingPriceReader.closingPricesFor(
                snapshotTime.toLocalDate(), KstClock.now().toLocalDate());
        if (closing.priceByStockCode().isEmpty()) {
            log.warn("시간외 등락률 기준가가 없어 키움 등락률을 그대로 쓴다: snapshotTime={}", snapshotTime);
            return Optional.empty();
        }
        return Optional.of(AfterHoursChangeRates.apply(priceMap, closing));
    }

    /**
     * 지도와 평균에 담을 종목. 거래정지가 연속 5거래일 이상 이어진 종목은 그 스냅샷 날짜 기준으로 뺀다 — 가격이 움직이지 않아
     * 등락률 0%로 평균을 끌어당기기 때문이다. 정지가 풀리면 가격이 다시 들어온 날부터 돌아온다.
     * includeSuspended면 이 종목도 담는다 — 업종 표는 분류를 보여 주는 표라 정지 종목도 원래 업종에 세어야 전체 종목 수와 맞는다.
     */
    private List<StockInfo> filterCandidates(
            List<Market> markets, LocalDateTime snapshotTime, boolean includeSuspended) {
        Set<String> suspendedStockCodes = includeSuspended
                ? Set.of()
                : stockTradingSuspensionService.findExcludedStockCodes(snapshotTime.toLocalDate());
        return stockInfoCacheService.getCache().values().stream()
                .filter(stockInfo -> markets.contains(stockInfo.getMarketType()))
                .filter(StockInfo::isActiveAndOrdinary)
                .filter(stockInfo -> !suspendedStockCodes.contains(stockInfo.getStockCode()))
                .toList();
    }

    private String normalizeSectorName(String sectorName) {
        if (sectorName == null || sectorName.isBlank()) {
            return UNSECTORED;
        }
        return sectorName;
    }

    private Map<String, MineStockSector> findStockSectorMap(Long userId) {
        return mineStockSectorRepository.findAllByIdUserIdAndMarket(userId, ClassificationMarket.KOREA).stream()
                .collect(Collectors.toMap(MineStockSector::getStockCode, Function.identity()));
    }

    /** 거래소 히트맵용: alias 없음(대·중·소분류 트리 전용 개념) */
    private HeatmapItem toHeatmapItem(
            StockInfo stockInfo, CachedStockPrice cachedPrice, List<MarketValueTierThreshold> sortedTiers) {
        return toHeatmapItem(stockInfo, cachedPrice, (String) null, sortedTiers);
    }

    private HeatmapItem toHeatmapItem(
            StockInfo stockInfo,
            CachedStockPrice cachedPrice,
            String alias,
            List<MarketValueTierThreshold> sortedTiers) {
        BigDecimal currentPrice = cachedPrice.currentPrice();
        BigDecimal changeRate = cachedPrice.changeRate();
        BigDecimal lastPrice = cachedPrice.lastPrice() == null ? stockInfo.getLastPrice() : cachedPrice.lastPrice();
        BigDecimal listCount = BigDecimal.valueOf(stockInfo.getListCount());
        BigDecimal currentMarketValue = currentPrice.multiply(listCount);
        BigDecimal baseMarketValue =
                MarketValueTierThresholdService.baseMarketValue(lastPrice, listCount, currentMarketValue);

        return new HeatmapItem(
                stockInfo.getStockCode(),
                stockInfo.getStockName(),
                alias,
                currentPrice,
                lastPrice,
                baseMarketValue,
                marketValueTierThresholdService.resolveTier(sortedTiers, baseMarketValue),
                changeRate,
                cachedPrice.snapshotTime(),
                currentMarketValue);
    }

    private Long mineDataUserId() {
        return marketryProperties.userIdOrPublished(CurrentUser.currentId());
    }
}
