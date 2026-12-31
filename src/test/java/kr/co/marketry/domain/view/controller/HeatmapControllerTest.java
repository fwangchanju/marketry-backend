package kr.co.marketry.domain.view.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import kr.co.marketry.domain.mine.service.MineSectorService;
import kr.co.marketry.domain.setting.service.ColorScaleService;
import kr.co.marketry.domain.setting.service.MarketValueTierThresholdService;
import kr.co.marketry.domain.stock.enums.MarketCalendarStatus;
import kr.co.marketry.domain.view.dto.HeatmapResponse;
import kr.co.marketry.domain.view.dto.HeatmapSnapshotDay;
import kr.co.marketry.domain.view.dto.MarketTradingScheduleResponse;
import kr.co.marketry.domain.view.dto.MarketTradingScheduleResponse.TimeWindow;
import kr.co.marketry.domain.view.dto.MonthCloses;
import kr.co.marketry.domain.view.enums.ChangeRateMode;
import kr.co.marketry.domain.view.enums.MarketQuery;
import kr.co.marketry.domain.view.service.HeatmapQueryService;
import kr.co.marketry.domain.view.service.MarketTradingScheduleService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

// 이 레포엔 컨트롤러 테스트도 @WebMvcTest 의존성도 없다(테스트 기준 문서 참고) — 여기서만 standaloneSetup으로
// 날짜 바인딩과 시간표 응답 형식을 좁게 확인한다. @WebMvcTest 등 새 의존성은 더하지 않는다.
class HeatmapControllerTest {

    private final HeatmapQueryService heatmapQueryService = mock(HeatmapQueryService.class);
    private final MarketTradingScheduleService tradingScheduleService = mock(MarketTradingScheduleService.class);
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new HeatmapController(
                    heatmapQueryService,
                    mock(kr.co.marketry.domain.stock.service.PriceAdjustmentService.class),
                    mock(MineSectorService.class),
                    mock(ColorScaleService.class),
                    mock(MarketValueTierThresholdService.class),
                    tradingScheduleService,
                    mock(kr.co.marketry.domain.view.service.NxtBlockedStockService.class),
                    mock(kr.co.marketry.domain.stock.service.DayFlowService.class)))
            .build();

    @Test
    void 시간표_조회는_날짜와_한국시각_문자열을_프론트에_전달한다() throws Exception {
        LocalDate date = LocalDate.of(2025, 11, 13);
        TimeWindow window = new TimeWindow(date.atTime(16, 40), date.atTime(17, 0));
        when(tradingScheduleService.getTradingSchedule(date))
                .thenReturn(new MarketTradingScheduleResponse(
                        date,
                        MarketCalendarStatus.TRADING_DAY,
                        null,
                        new TimeWindow(date.atTime(10, 0), date.atTime(16, 30)),
                        new TimeWindow(date.atTime(16, 40), date.atTime(20, 0)),
                        List.of(window)));

        mockMvc.perform(get("/api/map/trading-schedule?date=2025-11-13"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value("2025-11-13"))
                .andExpect(jsonPath("$.status").value("TRADING_DAY"))
                .andExpect(jsonPath("$.regularMarket.endTime").value("2025-11-13T16:30:00"))
                .andExpect(jsonPath("$.nxtOnlyWindows[0].startTime").value("2025-11-13T16:40:00"))
                .andExpect(jsonPath("$.nxtOnlyWindows[0].endTime").value("2025-11-13T17:00:00"));
    }

    @Test
    void 휴장일_조회는_달을_받아_날짜_문자열_목록을_준다() throws Exception {
        when(tradingScheduleService.getHolidays(YearMonth.of(2026, 12)))
                .thenReturn(List.of(LocalDate.of(2026, 12, 25)));

        mockMvc.perform(get("/api/map/holidays?month=2026-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value("2026-12-25"));
    }

    @Test
    void getHeatmap_snapshotTime이_LocalDateTime으로_바인딩된다() throws Exception {
        LocalDateTime snapshotTime = LocalDateTime.of(2026, 9, 22, 10, 5, 0);
        when(heatmapQueryService.getMineHeatmap(MarketQuery.KOSPI, snapshotTime, false, ChangeRateMode.DAILY, false))
                .thenReturn(HeatmapResponse.empty());

        mockMvc.perform(get("/api/map?market=KOSPI&isCustom=true&snapshotTime=2026-09-22T10:05:00"));

        verify(heatmapQueryService).getMineHeatmap(MarketQuery.KOSPI, snapshotTime, false, ChangeRateMode.DAILY, false);
    }

    @Test
    void getHeatmap_nxtOnly가_내_분류에도_전달된다() throws Exception {
        when(heatmapQueryService.getMineHeatmap(
                        eq(MarketQuery.KOSPI), isNull(), eq(true), eq(ChangeRateMode.DAILY), eq(false)))
                .thenReturn(HeatmapResponse.empty());

        mockMvc.perform(get("/api/map?market=KOSPI&isCustom=true&nxtOnly=true"));

        verify(heatmapQueryService)
                .getMineHeatmap(eq(MarketQuery.KOSPI), isNull(), eq(true), eq(ChangeRateMode.DAILY), eq(false));
    }

    @Test
    void getHeatmap_snapshotTime이_없으면_null로_바인딩된다() throws Exception {
        when(heatmapQueryService.getDefaultHeatmap(
                        eq(MarketQuery.KOSPI), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(false)))
                .thenReturn(HeatmapResponse.empty());

        mockMvc.perform(get("/api/map?market=KOSPI&isCustom=false"));

        verify(heatmapQueryService)
                .getDefaultHeatmap(eq(MarketQuery.KOSPI), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(false));
    }

    @Test
    void getHeatmap_nxtOnly가_거래소_분류에_전달된다() throws Exception {
        when(heatmapQueryService.getDefaultHeatmap(
                        eq(MarketQuery.KOSPI), isNull(), eq(true), eq(ChangeRateMode.DAILY), eq(false)))
                .thenReturn(HeatmapResponse.empty());

        mockMvc.perform(get("/api/map?market=KOSPI&isCustom=false&nxtOnly=true"));

        verify(heatmapQueryService)
                .getDefaultHeatmap(eq(MarketQuery.KOSPI), isNull(), eq(true), eq(ChangeRateMode.DAILY), eq(false));
    }

    @Test
    void getHeatmap_basis가_afterHours면_시간외_기준으로_전달된다() throws Exception {
        when(heatmapQueryService.getDefaultHeatmap(
                        eq(MarketQuery.KOSPI), isNull(), eq(false), eq(ChangeRateMode.AFTER_HOURS), eq(false)))
                .thenReturn(HeatmapResponse.empty());

        mockMvc.perform(get("/api/map?market=KOSPI&isCustom=false&basis=afterHours"));

        verify(heatmapQueryService)
                .getDefaultHeatmap(
                        eq(MarketQuery.KOSPI), isNull(), eq(false), eq(ChangeRateMode.AFTER_HOURS), eq(false));
    }

    @Test
    void getHeatmap_includeSuspended가_분류별로_전달된다() throws Exception {
        when(heatmapQueryService.getDefaultHeatmap(
                        eq(MarketQuery.ALL_STOCK), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(true)))
                .thenReturn(HeatmapResponse.empty());
        when(heatmapQueryService.getPublishedHeatmap(
                        eq(MarketQuery.ALL_STOCK), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(true)))
                .thenReturn(HeatmapResponse.empty());
        when(heatmapQueryService.getMineHeatmap(
                        eq(MarketQuery.ALL_STOCK), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(true)))
                .thenReturn(HeatmapResponse.empty());

        mockMvc.perform(get("/api/map?market=ALL_STOCK&source=KRX&includeSuspended=true"));
        mockMvc.perform(get("/api/map?market=ALL_STOCK&source=MARKETRY&includeSuspended=true"));
        mockMvc.perform(get("/api/map?market=ALL_STOCK&source=MINE&includeSuspended=true"));

        verify(heatmapQueryService)
                .getDefaultHeatmap(eq(MarketQuery.ALL_STOCK), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(true));
        verify(heatmapQueryService)
                .getPublishedHeatmap(
                        eq(MarketQuery.ALL_STOCK), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(true));
        verify(heatmapQueryService)
                .getMineHeatmap(eq(MarketQuery.ALL_STOCK), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(true));
    }

    @Test
    void getHeatmap_모르는_basis_값은_기본_기준으로_본다() throws Exception {
        when(heatmapQueryService.getDefaultHeatmap(
                        eq(MarketQuery.KOSPI), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(false)))
                .thenReturn(HeatmapResponse.empty());

        mockMvc.perform(get("/api/map?market=KOSPI&isCustom=false&basis=whatever"));

        verify(heatmapQueryService)
                .getDefaultHeatmap(eq(MarketQuery.KOSPI), isNull(), eq(false), eq(ChangeRateMode.DAILY), eq(false));
    }

    private static HeatmapResponse filledResponse(LocalDateTime snapshotTime) {
        return new HeatmapResponse(snapshotTime, List.of(), null, null, null, 0);
    }

    @Test
    void 지난_시각의_공용_분류_지도는_Cloudflare가_10분_보관하고_브라우저는_보관하지_않는다() throws Exception {
        LocalDateTime snapshotTime = LocalDateTime.of(2026, 12, 16, 10, 0, 0);
        when(heatmapQueryService.getPublishedHeatmap(
                        MarketQuery.ALL_STOCK, snapshotTime, false, ChangeRateMode.DAILY, false))
                .thenReturn(filledResponse(snapshotTime));

        mockMvc.perform(get("/api/map?market=ALL_STOCK&source=MARKETRY&snapshotTime=2026-12-16T10:00:00"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=0, public, s-maxage=600"));
    }

    @Test
    void 거래소_분류의_지난_시각_지도도_보관한다() throws Exception {
        LocalDateTime snapshotTime = LocalDateTime.of(2026, 12, 16, 10, 0, 0);
        when(heatmapQueryService.getDefaultHeatmap(MarketQuery.KOSPI, snapshotTime, false, ChangeRateMode.DAILY, false))
                .thenReturn(filledResponse(snapshotTime));

        mockMvc.perform(get("/api/map?market=KOSPI&source=KRX&snapshotTime=2026-12-16T10:00:00"))
                .andExpect(header().string("Cache-Control", "max-age=0, public, s-maxage=600"));
    }

    @Test
    void 내_분류_지도는_사람마다_달라_보관하지_않는다() throws Exception {
        LocalDateTime snapshotTime = LocalDateTime.of(2026, 12, 16, 10, 0, 0);
        when(heatmapQueryService.getMineHeatmap(MarketQuery.KOSPI, snapshotTime, false, ChangeRateMode.DAILY, false))
                .thenReturn(filledResponse(snapshotTime));

        mockMvc.perform(get("/api/map?market=KOSPI&source=MINE&snapshotTime=2026-12-16T10:00:00"))
                .andExpect(header().doesNotExist("Cache-Control"));
    }

    @Test
    void 시각을_주지_않은_최신_지도는_보관하지_않는다() throws Exception {
        when(heatmapQueryService.getPublishedHeatmap(MarketQuery.KOSPI, null, false, ChangeRateMode.DAILY, false))
                .thenReturn(filledResponse(LocalDateTime.of(2026, 12, 17, 10, 0, 0)));

        mockMvc.perform(get("/api/map?market=KOSPI&source=MARKETRY")).andExpect(header().doesNotExist("Cache-Control"));
    }

    @Test
    void 그_시각_자료가_없는_빈_응답은_보관하지_않는다() throws Exception {
        LocalDateTime snapshotTime = LocalDateTime.of(2026, 12, 9, 10, 0, 0);
        when(heatmapQueryService.getPublishedHeatmap(
                        MarketQuery.KOSPI, snapshotTime, false, ChangeRateMode.DAILY, false))
                .thenReturn(HeatmapResponse.empty());

        mockMvc.perform(get("/api/map?market=KOSPI&source=MARKETRY&snapshotTime=2026-12-09T10:00:00"))
                .andExpect(header().doesNotExist("Cache-Control"));
    }

    @Test
    void 한_달_종가는_날짜가_있을_때만_서버_앞에_10분_보관하게_한다() throws Exception {
        LocalDate date = LocalDate.of(2026, 12, 30);
        when(heatmapQueryService.getPublishedMonthCloses(YearMonth.of(2026, 12)))
                .thenReturn(new MonthCloses(List.of(new HeatmapSnapshotDay(date, date.atTime(15, 35))), List.of()));
        when(heatmapQueryService.getPublishedMonthCloses(YearMonth.of(2027, 1)))
                .thenReturn(new MonthCloses(List.of(), List.of()));

        mockMvc.perform(get("/api/map/month-closes?month=2026-12"))
                .andExpect(jsonPath("$.days[0].snapshotTime").value("2026-12-30T15:35:00"))
                .andExpect(header().string("Cache-Control", "max-age=0, public, s-maxage=600"));
        mockMvc.perform(get("/api/map/month-closes?month=2027-01")).andExpect(header().doesNotExist("Cache-Control"));
    }
}
