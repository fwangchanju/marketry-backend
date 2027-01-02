package kr.co.marketry.domain.view.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.stock.service.CalendarDayTimes;
import kr.co.marketry.domain.stock.service.MarketCalendarTimeService;
import kr.co.marketry.domain.view.dto.HeatmapGroupNode;
import kr.co.marketry.domain.view.dto.HeatmapItem;
import kr.co.marketry.domain.view.dto.HeatmapResponse;
import kr.co.marketry.domain.view.dto.HeatmapSnapshotDay;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeIndex;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeMarket;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.MonthLeader;
import kr.co.marketry.domain.view.dto.MarketOverviewItem;
import kr.co.marketry.domain.view.dto.MonthCloseGroup;
import kr.co.marketry.domain.view.dto.MonthCloseStock;
import kr.co.marketry.domain.view.dto.MonthCloses;
import kr.co.marketry.domain.view.enums.ChangeRateMode;
import kr.co.marketry.domain.view.enums.MarketQuery;
import kr.co.marketry.domain.view.service.HomeSummaryCalculator.RatedStock;
import kr.co.marketry.domain.view.service.HomeSummaryCalculator.ValueRange;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** HOME의 한국 칸. 그룹과 종목은 한국 MAP의 최신 MARKETRY 지도와, 이달 1위는 한국 CALENDAR와 같은 값이다. */
@Component
@RequiredArgsConstructor
class KoreaHomeMarketReader {
    // 이보다 앞선 시각은 프리마켓이라 지수가 움직이지 않는다. 화면의 지수 막대(useKoreaIndexBars.ts)와 같은 기준이다.
    private static final LocalTime INDEX_START = LocalTime.of(9, 0);

    private final HeatmapQueryService heatmapQueryService;
    private final MarketQueryService marketQueryService;
    private final MarketTradingScheduleService marketTradingScheduleService;
    private final MarketCalendarTimeService marketCalendarTimeService;
    private final HomePastRateCache pastRateCache;

    HomeMarket read(HomeSummarySettings settings, LocalDateTime now) {
        boolean nxtOnly = marketTradingScheduleService.isNxtOnly(now);
        HeatmapResponse map = findMap(null, nxtOnly);
        if (map.snapshotTime() == null) {
            return HomeMarket.empty(ClassificationMarket.KOREA);
        }
        Map<String, List<RatedStock>> stocksByGroup = findStocksByGroup(map);
        ValueRange range = settings.koreaRange();
        // CALENDAR는 NXT 단독 시간대에도 모든 종목으로 계산한다.
        HeatmapResponse wholeMap = nxtOnly ? findMap(null, false) : map;
        return new HomeMarket(
                ClassificationMarket.KOREA,
                map.snapshotTime(),
                findIndexes(),
                HomeSummaryCalculator.addLinks(
                        HomeSummaryCalculator.createGroups(
                                stocksByGroup, range, settings.averageMode(), settings.boxSizeRatio()),
                        settings.linkByGroup(ClassificationMarket.KOREA, findStableKeys(map))),
                HomeSummaryCalculator.findRisers(stocksByGroup, range),
                HomeSummaryCalculator.findFallers(stocksByGroup, range),
                findMonthLeader(wholeMap, settings, now));
    }

    private HeatmapResponse findMap(LocalDateTime snapshotTime, boolean nxtOnly) {
        return heatmapQueryService.getPublishedHeatmap(
                MarketQuery.ALL_STOCK, snapshotTime, nxtOnly, ChangeRateMode.DAILY);
    }

    private List<HomeIndex> findIndexes() {
        return marketQueryService.getMarketSummary().marketOverviews().items().stream()
                .map(overview -> new HomeIndex(indexName(overview.market()), findIndexRate(overview)))
                .toList();
    }

    private static BigDecimal findIndexRate(MarketOverviewItem overview) {
        return overview.snapshotTime().toLocalTime().isBefore(INDEX_START) ? null : overview.changeRate();
    }

    private static String indexName(Market market) {
        return switch (market) {
            case KOSPI -> "코스피";
            case KOSDAQ -> "코스닥";
        };
    }

    private MonthLeader findMonthLeader(HeatmapResponse live, HomeSummarySettings settings, LocalDateTime now) {
        LocalDate liveDate = live.snapshotTime().toLocalDate();
        YearMonth month = YearMonth.from(liveDate);
        List<HeatmapSnapshotDay> closeDays = findCloseDays(month, now);
        if (closeDays.isEmpty()) {
            // 월초에 그달 마감이 아직 없으면 지난달을 보인다.
            month = month.minusMonths(1);
            closeDays = findCloseDays(month, now);
        }
        List<Map<String, BigDecimal>> rates = new ArrayList<>(findCloseRates(month, closeDays, settings));
        boolean needsLive = YearMonth.from(liveDate).equals(month)
                && closeDays.stream().noneMatch(day -> day.date().equals(liveDate))
                && isRegularMarketOpened(liveDate, now);
        if (needsLive) {
            rates.add(findRates(findStocksByGroup(live), settings));
        }
        return HomeSummaryCalculator.findMonthLeader(month, rates);
    }

    /** 마감한 날만 고른다. 오늘은 종가 구간이 끝날 때까지 목록에 5분마다 바뀌는 시각으로 들어 있어 뺀다. */
    private List<HeatmapSnapshotDay> findCloseDays(YearMonth month, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        CalendarDayTimes todayTimes = marketCalendarTimeService.resolve(today);
        boolean isTodayOpen = todayTimes.holiday() == false && now.isBefore(todayTimes.closingWindowEnd());
        return heatmapQueryService.getClosingSnapshotDays(MarketQuery.ALL_STOCK, month).stream()
                .filter(day -> isTodayOpen == false || day.date().equals(today) == false)
                .toList();
    }

    private boolean isRegularMarketOpened(LocalDate date, LocalDateTime now) {
        return marketCalendarTimeService
                .findRegularMarketStart(date)
                .filter(start -> now.isBefore(start) == false)
                .isPresent();
    }

    private List<Map<String, BigDecimal>> findCloseRates(
            YearMonth month, List<HeatmapSnapshotDay> closeDays, HomeSummarySettings settings) {
        return pastRateCache.get(
                ClassificationMarket.KOREA,
                closeDays.stream().map(HeatmapSnapshotDay::snapshotTime).toList(),
                settings,
                () -> loadCloseRates(month, closeDays, settings));
    }

    private List<Map<String, BigDecimal>> loadCloseRates(
            YearMonth month, List<HeatmapSnapshotDay> closeDays, HomeSummarySettings settings) {
        MonthCloses closes = heatmapQueryService.getPublishedMonthCloses(month);
        Map<LocalDateTime, Map<String, BigDecimal>> ratesByTime = new LinkedHashMap<>();
        int index = 0;
        for (HeatmapSnapshotDay day : closes.days()) {
            ratesByTime.put(day.snapshotTime(), findRates(findStocksByGroup(closes, index), settings));
            index++;
        }
        // 한 달치에는 오늘이 없다. 마감한 오늘은 그날 지도로 채운다.
        return closeDays.stream()
                .map(day -> ratesByTime.containsKey(day.snapshotTime())
                        ? ratesByTime.get(day.snapshotTime())
                        : findRates(findStocksByGroup(findMap(day.snapshotTime(), false)), settings))
                .toList();
    }

    private static Map<String, BigDecimal> findRates(
            Map<String, List<RatedStock>> stocksByGroup, HomeSummarySettings settings) {
        return HomeSummaryCalculator.rateByGroup(stocksByGroup, settings.koreaRange(), settings.averageMode());
    }

    private static Map<String, String> findStableKeys(HeatmapResponse map) {
        return map.items().stream()
                .filter(group -> group.stableKey() != null)
                .collect(Collectors.toMap(HeatmapGroupNode::groupName, HeatmapGroupNode::stableKey));
    }

    private static Map<String, List<RatedStock>> findStocksByGroup(HeatmapResponse map) {
        return map.items().stream().collect(Collectors.toMap(HeatmapGroupNode::groupName, group -> collectItems(group)
                .map(item -> new RatedStock(
                        item.stockCode(),
                        item.alias() == null ? item.stockName() : item.alias(),
                        item.changeRate(),
                        item.totalMarketValue()))
                .toList()));
    }

    private static Stream<HeatmapItem> collectItems(HeatmapGroupNode group) {
        return Stream.concat(
                group.items().stream(), group.children().stream().flatMap(KoreaHomeMarketReader::collectItems));
    }

    private static Map<String, List<RatedStock>> findStocksByGroup(MonthCloses closes, int dayIndex) {
        return closes.groups().stream()
                .collect(Collectors.toMap(MonthCloseGroup::groupName, group -> collectStocks(group)
                        .map(stock -> toRatedStock(stock, dayIndex))
                        .filter(Objects::nonNull)
                        .toList()));
    }

    private static Stream<MonthCloseStock> collectStocks(MonthCloseGroup group) {
        return Stream.concat(
                group.stocks().stream(), group.children().stream().flatMap(KoreaHomeMarketReader::collectStocks));
    }

    /** 그날 지도에 없던 종목은 null이다. */
    private static RatedStock toRatedStock(MonthCloseStock stock, int dayIndex) {
        BigDecimal changeRate = stock.changeRates().get(dayIndex);
        if (changeRate == null) {
            return null;
        }
        return new RatedStock(
                stock.stockCode(),
                stock.stockName(),
                changeRate,
                stock.totalMarketValues().get(dayIndex));
    }
}
