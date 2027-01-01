package kr.co.marketry.domain.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.stock.service.CalendarDayTimes;
import kr.co.marketry.domain.stock.service.MarketCalendarTimeService;
import kr.co.marketry.domain.view.dto.HeatmapGroupNode;
import kr.co.marketry.domain.view.dto.HeatmapItem;
import kr.co.marketry.domain.view.dto.HeatmapResponse;
import kr.co.marketry.domain.view.dto.HeatmapSnapshotDay;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeMarket;
import kr.co.marketry.domain.view.dto.MarketOverviewItem;
import kr.co.marketry.domain.view.dto.MarketSummaryResponse;
import kr.co.marketry.domain.view.dto.MonthCloseGroup;
import kr.co.marketry.domain.view.dto.MonthCloseStock;
import kr.co.marketry.domain.view.dto.MonthCloses;
import kr.co.marketry.domain.view.dto.SnapshotResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class KoreaHomeMarketReaderTest {
    private static final HomeSummarySettings SETTINGS = HomeSummarySettings.from(Map.of());
    private static final BigDecimal LARGE = new BigDecimal("1000000000000");
    private static final LocalDate YESTERDAY = LocalDate.of(2026, 12, 29);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);
    private static final HeatmapSnapshotDay YESTERDAY_CLOSE =
            new HeatmapSnapshotDay(YESTERDAY, YESTERDAY.atTime(15, 40));

    private final HeatmapQueryService heatmapQueryService = mock(HeatmapQueryService.class);
    private final MarketQueryService marketQueryService = mock(MarketQueryService.class);
    private final MarketTradingScheduleService scheduleService = mock(MarketTradingScheduleService.class);
    private final MarketCalendarTimeService calendarTimeService = mock(MarketCalendarTimeService.class);
    private final KoreaHomeMarketReader reader = new KoreaHomeMarketReader(
            heatmapQueryService, marketQueryService, scheduleService, calendarTimeService, new HomePastRateCache());

    @BeforeEach
    void stubDay() {
        when(calendarTimeService.resolve(any(LocalDate.class))).thenAnswer(invocation -> {
            LocalDate date = invocation.getArgument(0);
            return new CalendarDayTimes(
                    false,
                    date.atTime(8, 0),
                    date.atTime(20, 0),
                    date.atTime(15, 30),
                    date.atTime(15, 30),
                    date.atTime(15, 40));
        });
        when(calendarTimeService.findRegularMarketStart(any()))
                .thenAnswer(invocation ->
                        Optional.of(invocation.<LocalDate>getArgument(0).atTime(9, 0)));
        when(heatmapQueryService.getPublishedMonthCloses(any())).thenReturn(monthCloses(YESTERDAY_CLOSE, "10"));
    }

    @Test
    void 장중에는_마감한_날에_지금_시세를_이어_붙인다() {
        stubLive(TODAY.atTime(10, 0), "10");
        stubCloseDays(YESTERDAY_CLOSE, new HeatmapSnapshotDay(TODAY, TODAY.atTime(10, 0)));

        HomeMarket market = reader.read(SETTINGS, TODAY.atTime(10, 2));

        assertThat(market.monthLeader().changeRate()).isEqualByComparingTo("21");
        assertThat(market.indexes().getFirst().changeRate()).isEqualByComparingTo("0.5");
    }

    @Test
    void 프리마켓에는_지수를_비우고_월간에_오늘을_넣지_않는다() {
        stubLive(TODAY.atTime(8, 30), "10");
        stubCloseDays(YESTERDAY_CLOSE);

        HomeMarket market = reader.read(SETTINGS, TODAY.atTime(8, 32));

        assertThat(market.indexes().getFirst().changeRate()).isNull();
        assertThat(market.monthLeader().changeRate()).isEqualByComparingTo("10");
    }

    @Test
    void 마감한_오늘은_애프터마켓_시세가_아니라_그날_종가로_잇는다() {
        LocalDateTime close = TODAY.atTime(15, 40);
        stubLive(TODAY.atTime(20, 0), "50");
        stubCloseDays(YESTERDAY_CLOSE, new HeatmapSnapshotDay(TODAY, close));
        when(heatmapQueryService.getPublishedHeatmap(any(), eq(close), anyBoolean(), any()))
                .thenReturn(map(close, "20"));

        HomeMarket market = reader.read(SETTINGS, TODAY.atTime(20, 2));

        assertThat(market.monthLeader().changeRate()).isEqualByComparingTo("32");
        assertThat(market.groups().getFirst().changeRate()).isEqualByComparingTo("50");
    }

    @Test
    void 약칭이_있으면_종목_이름_대신_쓴다() {
        stubLive(TODAY.atTime(10, 0), "10");
        stubCloseDays(YESTERDAY_CLOSE);

        assertThat(reader.read(SETTINGS, TODAY.atTime(10, 2))
                        .risers()
                        .getFirst()
                        .name())
                .isEqualTo("약칭");
    }

    private void stubCloseDays(HeatmapSnapshotDay... days) {
        when(heatmapQueryService.getClosingSnapshotDays(any(), any())).thenReturn(List.of(days));
    }

    private void stubLive(LocalDateTime time, String changeRate) {
        when(heatmapQueryService.getPublishedHeatmap(any(), isNull(), anyBoolean(), any()))
                .thenReturn(map(time, changeRate));
        MarketOverviewItem kospi = MarketOverviewItem.fromDaily(
                Market.KOSPI, BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("0.5"), BigDecimal.ONE, time);
        when(marketQueryService.getMarketSummary())
                .thenReturn(new MarketSummaryResponse(new SnapshotResponse<>(time, List.of(kospi))));
    }

    private static HeatmapResponse map(LocalDateTime time, String changeRate) {
        HeatmapItem item = new HeatmapItem(
                "000001",
                "종목",
                "약칭",
                BigDecimal.ONE,
                BigDecimal.ONE,
                LARGE,
                "",
                new BigDecimal(changeRate),
                time,
                LARGE);
        HeatmapGroupNode child = HeatmapGroupNode.leaf(2L, "은행", LARGE, List.of(item));
        HeatmapGroupNode root = new HeatmapGroupNode(1L, "금융", false, LARGE, List.of(child), List.of());
        return new HeatmapResponse(time, List.of(root), null, null, null, 0);
    }

    private static MonthCloses monthCloses(HeatmapSnapshotDay day, String changeRate) {
        MonthCloseStock stock = new MonthCloseStock(
                "000001", "종목", List.of(BigDecimal.ONE), List.of(new BigDecimal(changeRate)), List.of(LARGE));
        return new MonthCloses(
                List.of(day), List.of(new MonthCloseGroup(1L, "금융", false, "key", List.of(), List.of(stock))));
    }
}
