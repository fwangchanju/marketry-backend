package kr.co.marketry.domain.view.controller;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.custom.dto.CustomScaleResponse;
import kr.co.marketry.domain.custom.dto.CustomValueTierItem;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import kr.co.marketry.domain.custom.service.CustomScaleService;
import kr.co.marketry.domain.custom.service.CustomSectorService;
import kr.co.marketry.domain.custom.service.CustomValueTierThresholdService;
import kr.co.marketry.domain.stock.service.PriceAdjustmentService;
import kr.co.marketry.domain.view.dto.MarketTradingScheduleResponse;
import kr.co.marketry.domain.view.dto.NxtBlockedStock;
import kr.co.marketry.domain.view.dto.StockCatalogItem;
import kr.co.marketry.domain.view.dto.TradingDayGapResponse;
import kr.co.marketry.domain.view.dto.TreemapResponse;
import kr.co.marketry.domain.view.dto.TreemapSnapshotDay;
import kr.co.marketry.domain.view.enums.ChangeRateMode;
import kr.co.marketry.domain.view.enums.ClassificationSource;
import kr.co.marketry.domain.view.enums.MarketQuery;
import kr.co.marketry.domain.view.service.MarketTradingScheduleService;
import kr.co.marketry.domain.view.service.NxtBlockedStockService;
import kr.co.marketry.domain.view.service.TreemapQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping("/api/map")
@RestController
@RequiredArgsConstructor
public class TreemapController {

    /**
     * 지난 시각의 공용 분류(거래소·MARKETRY) 지도를 Cloudflare가 보관하는 시간. 지난 시각의 시세는 바뀌지 않지만, 운영에서 업종 분류를 고치면
     * 지난 시각 지도에도 바로 반영되므로 길게 두지 않는다 — 고친 뒤 늦어도 이 시간 안에 보인다. 하루 재생처럼 같은 시각을 여러 사람이 차례로 받을 때
     * 맥미니가 시각마다 한 번만 만들게 하려는 것이다(2026-12-17 사용자 결정). 브라우저는 보관하지 않는다(max-age=0).
     */
    static final Duration SHARED_SNAPSHOT_EDGE_CACHE_DURATION = Duration.ofMinutes(10);

    private final TreemapQueryService treemapQueryService;
    private final PriceAdjustmentService priceAdjustmentService;
    private final CustomSectorService customSectorService;
    private final CustomScaleService customScaleService;
    private final CustomValueTierThresholdService customValueTierThresholdService;
    private final MarketTradingScheduleService marketTradingScheduleService;
    private final NxtBlockedStockService nxtBlockedStockService;

    @GetMapping
    public ResponseEntity<TreemapResponse> getTreemap(
            @RequestParam MarketQuery market,
            @RequestParam(defaultValue = "false") boolean isCustom,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    LocalDateTime snapshotTime,
            @RequestParam(defaultValue = "false") boolean nxtOnly,
            @RequestParam(defaultValue = "daily") String basis,
            @RequestParam(defaultValue = "false") boolean includeSuspended) {
        // nxtOnly는 모든 분류에서 NXT 거래 가능 종목만 남긴다.
        // basis=afterHours면 등락률을 그날 정규장 종가 대비로 계산한다(그 스냅샷 날짜의 15:40 이후에만 적용).
        // source가 없으면 옛 프런트 호환으로 isCustom(true=내 분류, false=거래소)을 따른다.
        // includeSuspended는 연속 5거래일 정지로 지도·평균에서 빼는 종목도 담는다 — 업종 표가 전체 종목 수와 맞도록 업종 표만 켠다.
        ChangeRateMode changeRateMode = ChangeRateMode.parse(basis);
        ClassificationSource classificationSource = ClassificationSource.resolve(source, isCustom);
        TreemapResponse response =
                switch (classificationSource) {
                    case KRX ->
                        treemapQueryService.getDefaultTreemap(
                                market, snapshotTime, nxtOnly, changeRateMode, includeSuspended);
                    case MARKETRY ->
                        treemapQueryService.getPublishedTreemap(
                                market, snapshotTime, nxtOnly, changeRateMode, includeSuspended);
                    case MINE ->
                        treemapQueryService.getCustomTreemap(
                                market, snapshotTime, nxtOnly, changeRateMode, includeSuspended);
                };
        if (!isSharedSnapshot(classificationSource, snapshotTime, response)) {
            // 최신 지도·내 분류·빈 응답은 지금처럼 보안 설정의 저장 금지 헤더를 그대로 쓴다.
            return ResponseEntity.ok(response);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ZERO)
                        .sMaxAge(SHARED_SNAPSHOT_EDGE_CACHE_DURATION)
                        .cachePublic())
                .body(response);
    }

    /**
     * 모든 사람에게 같은 지난 시각 지도인지. 내 분류(MINE)는 사람마다 달라 보관하면 남의 분류가 보일 수 있고, 시각을 주지 않은 요청은 최신 지도라
     * 5분마다 바뀌며, 빈 응답은 그 시각 자료가 아직 없거나 지워진 것이라 보관하지 않는다.
     */
    static boolean isSharedSnapshot(
            ClassificationSource classificationSource, LocalDateTime snapshotTime, TreemapResponse response) {
        return classificationSource != ClassificationSource.MINE
                && snapshotTime != null
                && response.snapshotTime() != null;
    }

    /** 달력에 쓰는 날짜 목록 — month는 yyyy-MM. */
    @GetMapping("/snapshot-days")
    public List<TreemapSnapshotDay> getSnapshotDays(
            @RequestParam MarketQuery market, @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return treemapQueryService.getClosingSnapshotDays(market, month);
    }

    /** from(포함하지 않음)~to(포함) 사이의 거래일 수 — 날짜는 yyyy-MM-dd. */
    @GetMapping("/price-adjustments")
    public Map<String, BigDecimal> getPriceAdjustments(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return priceAdjustmentService.factorsBetween(from, to);
    }

    @GetMapping("/trading-day-gap")
    public TradingDayGapResponse getTradingDayGap(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return treemapQueryService.getTradingDayGap(from, to);
    }

    @GetMapping("/stock-catalog")
    public List<StockCatalogItem> getStockCatalog() {
        return treemapQueryService.getStockCatalog();
    }

    @GetMapping("/trading-schedule")
    public MarketTradingScheduleResponse getTradingSchedule(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return marketTradingScheduleService.getTradingSchedule(date);
    }

    /** NXT 단독 시간대 팝업의 '오늘 거래 불가' 줄. 7시 종목 정보 동기화가 바꾸는 값이라 하루 안에서는 같다. */
    @GetMapping("/nxt-blocked-stocks")
    public List<NxtBlockedStock> getNxtBlockedStocks() {
        return nxtBlockedStockService.findBlockedStocks(LocalDate.now(Zone.KST.zoneId()));
    }

    @GetMapping("/value-tiers")
    public List<CustomValueTierItem> getValueTiers() {
        return customValueTierThresholdService.getDefaultValueTiers();
    }

    @GetMapping("/scale")
    public CustomScaleResponse getScale() {
        return customScaleService.getDefaultScale();
    }

    @PostMapping("/excluded-sectors/{sectorId}")
    public void registerExcludedSector(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market, @PathVariable Long sectorId) {
        customSectorService.exclude(market, sectorId);
    }

    @DeleteMapping("/excluded-sectors/{sectorId}")
    public void unregisterExcludedSector(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market, @PathVariable Long sectorId) {
        customSectorService.include(market, sectorId);
    }
}
