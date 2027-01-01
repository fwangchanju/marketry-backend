package kr.co.marketry.domain.view.controller;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.common.util.SharedSnapshotResponse;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.service.MineGroupService;
import kr.co.marketry.domain.setting.dto.ColorScaleResponse;
import kr.co.marketry.domain.setting.dto.MarketValueTierItem;
import kr.co.marketry.domain.setting.service.ColorScaleService;
import kr.co.marketry.domain.setting.service.MarketValueTierThresholdService;
import kr.co.marketry.domain.stock.dto.DayFlow;
import kr.co.marketry.domain.stock.service.DayFlowService;
import kr.co.marketry.domain.stock.service.PriceAdjustmentService;
import kr.co.marketry.domain.view.dto.HeatmapResponse;
import kr.co.marketry.domain.view.dto.HeatmapSnapshotDay;
import kr.co.marketry.domain.view.dto.MarketTradingScheduleResponse;
import kr.co.marketry.domain.view.dto.MonthCloses;
import kr.co.marketry.domain.view.dto.NxtBlockedStock;
import kr.co.marketry.domain.view.dto.StockCatalogItem;
import kr.co.marketry.domain.view.dto.TradingDayGapResponse;
import kr.co.marketry.domain.view.enums.ChangeRateMode;
import kr.co.marketry.domain.view.enums.ClassificationSource;
import kr.co.marketry.domain.view.enums.MarketQuery;
import kr.co.marketry.domain.view.service.HeatmapQueryService;
import kr.co.marketry.domain.view.service.MarketTradingScheduleService;
import kr.co.marketry.domain.view.service.NxtBlockedStockService;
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
public class HeatmapController {

    /**
     * 지난 시각의 공용 분류(거래소·MARKETRY) 지도를 Cloudflare가 보관하는 시간. 지난 시각의 시세는 바뀌지 않지만, 운영에서 업종 분류를 고치면
     * 지난 시각 지도에도 바로 반영되므로 길게 두지 않는다 — 고친 뒤 늦어도 이 시간 안에 보인다. 하루 재생처럼 같은 시각을 여러 사람이 차례로 받을 때
     * 맥미니가 시각마다 한 번만 만들게 하려는 것이다(2026-12-17 사용자 결정). 브라우저는 보관하지 않는다(max-age=0).
     */
    static final Duration SHARED_SNAPSHOT_EDGE_CACHE_DURATION = Duration.ofMinutes(10);

    private final HeatmapQueryService heatmapQueryService;
    private final PriceAdjustmentService priceAdjustmentService;
    private final MineGroupService mineGroupService;
    private final ColorScaleService colorScaleService;
    private final MarketValueTierThresholdService marketValueTierThresholdService;
    private final MarketTradingScheduleService marketTradingScheduleService;
    private final NxtBlockedStockService nxtBlockedStockService;
    private final DayFlowService dayFlowService;

    @GetMapping
    public ResponseEntity<HeatmapResponse> getHeatmap(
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
        // source가 없으면 옛 프런트 호환으로 isCustom(true=내 기준, false=거래소)을 따른다.
        // includeSuspended는 연속 5거래일 정지로 지도·평균에서 빼는 종목도 담는다 — 업종 표가 전체 종목 수와 맞도록 업종 표만 켠다.
        ChangeRateMode changeRateMode = ChangeRateMode.parse(basis);
        ClassificationSource classificationSource = ClassificationSource.resolve(source, isCustom);
        HeatmapResponse response =
                switch (classificationSource) {
                    case KRX ->
                        heatmapQueryService.getDefaultHeatmap(
                                market, snapshotTime, nxtOnly, changeRateMode, includeSuspended);
                    case MARKETRY ->
                        heatmapQueryService.getPublishedHeatmap(
                                market, snapshotTime, nxtOnly, changeRateMode, includeSuspended);
                    case MINE ->
                        heatmapQueryService.getMineHeatmap(
                                market, snapshotTime, nxtOnly, changeRateMode, includeSuspended);
                };
        if (!isSharedSnapshot(classificationSource, snapshotTime, response)) {
            // 최신 지도·내 기준·빈 응답은 지금처럼 보안 설정의 저장 금지 헤더를 그대로 쓴다.
            return ResponseEntity.ok(response);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ZERO)
                        .sMaxAge(SHARED_SNAPSHOT_EDGE_CACHE_DURATION)
                        .cachePublic())
                .body(response);
    }

    /**
     * 모든 사람에게 같은 지난 시각 지도인지. 내 기준(MINE)는 사람마다 달라 보관하면 남의 분류가 보일 수 있고, 시각을 주지 않은 요청은 최신 지도라
     * 5분마다 바뀌며, 빈 응답은 그 시각 자료가 아직 없거나 지워진 것이라 보관하지 않는다.
     */
    static boolean isSharedSnapshot(
            ClassificationSource classificationSource, LocalDateTime snapshotTime, HeatmapResponse response) {
        return classificationSource != ClassificationSource.MINE
                && snapshotTime != null
                && response.snapshotTime() != null;
    }

    /** 달력에 쓰는 날짜 목록 — month는 yyyy-MM. */
    @GetMapping("/snapshot-days")
    public List<HeatmapSnapshotDay> getSnapshotDays(
            @RequestParam MarketQuery market, @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return heatmapQueryService.getClosingSnapshotDays(market, month);
    }

    /** 한국 CALENDAR·TREND의 한 달 종가 — month는 yyyy-MM. 지난 날짜의 MARKETRY 값만 담아 누구에게나 같다. */
    @GetMapping("/month-closes")
    public ResponseEntity<MonthCloses> getMonthCloses(
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        MonthCloses closes = heatmapQueryService.getPublishedMonthCloses(month);
        return SharedSnapshotResponse.of(closes, closes.days().isEmpty() == false);
    }

    /** GRAPH의 선이 쓴다. 하루 안의 두 시각 사이에 저장된 종목별 등락률을 한 번에 준다(코스피·코스닥 함께). */
    @GetMapping("/day-flow")
    public ResponseEntity<DayFlow> getDayFlow(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        DayFlow flow = dayFlowService.findKorea(from, to);
        return SharedSnapshotResponse.of(flow, flow.isCompleteUntil(to));
    }

    @GetMapping("/price-adjustments")
    public Map<String, BigDecimal> getPriceAdjustments(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return priceAdjustmentService.factorsBetween(from, to);
    }

    /** from(포함하지 않음)~to(포함) 사이의 거래일 수 — 날짜는 yyyy-MM-dd. */
    @GetMapping("/trading-day-gap")
    public TradingDayGapResponse getTradingDayGap(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return heatmapQueryService.getTradingDayGap(from, to);
    }

    @GetMapping("/stock-catalog")
    public List<StockCatalogItem> getStockCatalog() {
        return heatmapQueryService.getStockCatalog();
    }

    @GetMapping("/trading-schedule")
    public MarketTradingScheduleResponse getTradingSchedule(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return marketTradingScheduleService.getTradingSchedule(date);
    }

    /** 한국 달력이 막을 휴장일 — month는 yyyy-MM. */
    @GetMapping("/holidays")
    public List<LocalDate> getHolidays(@RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return marketTradingScheduleService.getHolidays(month);
    }

    /** NXT 단독 시간대 팝업의 '오늘 거래 불가' 줄. 7시 종목 정보 동기화가 바꾸는 값이라 하루 안에서는 같다. */
    @GetMapping("/nxt-blocked-stocks")
    public List<NxtBlockedStock> getNxtBlockedStocks() {
        return nxtBlockedStockService.findBlockedStocks(LocalDate.now(Zone.KST.zoneId()));
    }

    @GetMapping("/value-tiers")
    public List<MarketValueTierItem> getValueTiers() {
        return marketValueTierThresholdService.getDefaultValueTiers();
    }

    @GetMapping("/scale")
    public ColorScaleResponse getScale() {
        return colorScaleService.getDefaultScale();
    }

    @PostMapping({"/excluded-groups/{groupId}", "/excluded-sectors/{groupId}"})
    public void registerExcludedGroup(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market, @PathVariable Long groupId) {
        mineGroupService.exclude(market, groupId);
    }

    @DeleteMapping({"/excluded-groups/{groupId}", "/excluded-sectors/{groupId}"})
    public void unregisterExcludedGroup(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market, @PathVariable Long groupId) {
        mineGroupService.include(market, groupId);
    }
}
