package kr.co.marketry.domain.view.controller;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse;
import kr.co.marketry.domain.view.dto.MarketOverviewItem;
import kr.co.marketry.domain.view.dto.MarketSummaryResponse;
import kr.co.marketry.domain.view.service.HomeSummaryService;
import kr.co.marketry.domain.view.service.MarketIndexHistoryService;
import kr.co.marketry.domain.view.service.MarketQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping("/api")
@RestController
@RequiredArgsConstructor
public class MarketController {

    private final MarketQueryService marketQueryService;
    private final MarketIndexHistoryService marketIndexHistoryService;
    private final HomeSummaryService homeSummaryService;

    @GetMapping("/market-index-history")
    public List<MarketOverviewItem> getMarketIndexHistory(
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return marketIndexHistoryService.getClosingHistory(month);
    }

    @GetMapping("/market-index-history/intraday")
    public List<MarketOverviewItem> getMarketIndexIntraday(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return marketIndexHistoryService.getIntradayHistory(date);
    }

    @GetMapping("/summary")
    public MarketSummaryResponse getMarketSummary() {
        return marketQueryService.getMarketSummary();
    }

    /** HOME의 국가 네 칸. 모두에게 같은 DEFAULT 설정으로 계산한 작은 요약 하나다. */
    @GetMapping("/home-summary")
    public HomeSummaryResponse getHomeSummary() {
        return homeSummaryService.getSummary();
    }
}
