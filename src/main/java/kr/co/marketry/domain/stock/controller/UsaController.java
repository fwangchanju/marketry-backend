package kr.co.marketry.domain.stock.controller;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import kr.co.marketry.common.util.SharedSnapshotResponse;
import kr.co.marketry.domain.auth.service.AuthenticatedUserPrincipal;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.service.PublishedClassificationService;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Category;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Classification;
import kr.co.marketry.domain.stock.collector.UsaConstituents;
import kr.co.marketry.domain.stock.dto.DayFlow;
import kr.co.marketry.domain.stock.service.DayFlowService;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService.IndexClose;
import kr.co.marketry.domain.stock.service.OverseasIndexQuoteService;
import kr.co.marketry.domain.stock.service.OverseasIndexQuoteService.IndexQuote;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService.QuoteSnapshot;
import kr.co.marketry.domain.stock.service.UsaStockKoreanNameService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 미국 화면의 조회 API다. 관리자와 특별 회원만 본다. 수정은 /api/admin 아래 API가 맡는다.
@RestController
@RequestMapping("/api/usa")
@RequiredArgsConstructor
public class UsaController {
    private static final String MARKET = "USA";
    private static final String INDEX_MARKET = "SP500";

    private final OverseasStockQuoteService quoteService;
    private final DayFlowService dayFlowService;
    private final PublishedClassificationService publishedClassifications;
    private final UsaConstituents constituents;
    private final OverseasIndexCloseService indexCloseService;
    private final OverseasIndexQuoteService indexQuoteService;
    private final UsaStockKoreanNameService nameService;

    @GetMapping("/quotes")
    public ResponseEntity<QuoteSnapshot> findQuotes(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    LocalDateTime snapshotTime) {
        QuoteSnapshot snapshot = quoteService.findQuotes(MARKET, snapshotTime);
        // 지난 시각을 지정한 응답은 누구에게나 같아서 서버 앞이 보관해도 된다(하루 재생이 같은 시각을 여러 사람이 받는다).
        boolean shared = snapshotTime != null
                && snapshot.snapshotTime() != null
                && !snapshot.quotes().isEmpty();
        return SharedSnapshotResponse.of(snapshot, shared);
    }

    // GRAPH의 선이 쓴다. 하루 안의 두 시각 사이에 저장된 종목별 등락률을 한 번에 준다.
    @GetMapping("/quotes/day-flow")
    public ResponseEntity<DayFlow> findDayFlow(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        DayFlow flow = dayFlowService.findOverseas(MARKET, from, to);
        return SharedSnapshotResponse.of(flow, flow.isCompleteUntil(to));
    }

    @GetMapping("/quotes/snapshots")
    public List<LocalDateTime> findSnapshotTimes(@AuthenticationPrincipal AuthenticatedUserPrincipal principal) {
        return quoteService.findSnapshotTimes(MARKET);
    }

    @GetMapping("/quotes/previous-trading-day")
    public LocalDate findPreviousTradingDay(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return quoteService.findPreviousTradingDay(MARKET, date);
    }

    @GetMapping("/index-closes")
    public List<IndexClose> findIndexCloses(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return indexCloseService.findCloses(INDEX_MARKET, from, to);
    }

    @GetMapping("/index-quotes")
    public List<IndexQuote> findIndexQuotes(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return indexQuoteService.findQuotes(INDEX_MARKET, date);
    }

    @GetMapping("/classifications")
    public Map<String, Classification> findClassifications(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal) {
        return publishedClassifications.findClassifications(ClassificationMarket.USA);
    }

    // 설정창 맨 아래 "업데이트" 시각 — MARKETRY 분류를 마지막으로 업데이트하거나 롤백한 시각(없으면 null). 모든 사용자에게 보인다.
    @GetMapping("/classification-published-at")
    public PublishedAt findClassificationPublishedAt() {
        return new PublishedAt(publishedClassifications
                .findPublishedAt(ClassificationMarket.USA)
                .orElse(null));
    }

    public record PublishedAt(LocalDateTime publishedAt) {}

    @GetMapping("/categories")
    public List<Category> findCategories(@AuthenticationPrincipal AuthenticatedUserPrincipal principal) {
        return publishedClassifications.findCategories(ClassificationMarket.USA);
    }

    @GetMapping("/stocks")
    public List<StockInfo> findStocks(@AuthenticationPrincipal AuthenticatedUserPrincipal principal) {
        return constituents.top().stream()
                .map(constituent -> new StockInfo(constituent.symbol(), constituent.name(), constituent.adr()))
                .toList();
    }

    /** adr이 참이면 화면이 종목명 뒤에 예탁증서 표시를 붙인다. */
    public record StockInfo(String symbol, String name, boolean adr) {}

    @GetMapping("/stock-names")
    public Map<String, String> findStockNames(@AuthenticationPrincipal AuthenticatedUserPrincipal principal) {
        return nameService.findAll();
    }
}
