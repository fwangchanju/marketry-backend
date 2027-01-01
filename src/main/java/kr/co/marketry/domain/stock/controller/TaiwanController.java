package kr.co.marketry.domain.stock.controller;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.common.util.SharedSnapshotResponse;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.service.PublishedClassificationService;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Category;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Classification;
import kr.co.marketry.domain.stock.collector.TaiwanStocks;
import kr.co.marketry.domain.stock.dto.DayFlow;
import kr.co.marketry.domain.stock.service.DayFlowService;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService.IndexClose;
import kr.co.marketry.domain.stock.service.OverseasIndexQuoteService;
import kr.co.marketry.domain.stock.service.OverseasIndexQuoteService.IndexQuote;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService.QuoteSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 대만 화면의 조회 전용 API다. 분류는 MARKETRY 분류(기본)와 거래소 업종(source=EXCHANGE) 두 가지다. MARKETRY는 관리자가 내 기준에서 올린 분류이고, 아직 올린 적이 없으면 종목 목록에 적힌 처음 분류를 준다. */
@RestController
@RequestMapping("/api/taiwan")
@RequiredArgsConstructor
public class TaiwanController {
    private static final String MARKET = "TAIWAN";
    private static final String INDEX_MARKET = "TAIEX";

    private final OverseasStockQuoteService quoteService;
    private final DayFlowService dayFlowService;
    private final TaiwanStocks stocks;
    private final PublishedClassificationService publishedClassifications;
    private final OverseasIndexCloseService indexCloseService;
    private final OverseasIndexQuoteService indexQuoteService;

    @GetMapping("/quotes")
    public ResponseEntity<QuoteSnapshot> findQuotes(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    LocalDateTime snapshotTime) {
        QuoteSnapshot snapshot = quoteService.findQuotes(MARKET, snapshotTime);
        // 지난 날짜만 서버 앞이 보관한다. 오늘 값은 다음 회차가 마지막 칸을 덮어쓰고 장이 끝나면 거래소 종가로 바뀐다.
        boolean shared = snapshotTime != null
                && snapshotTime.toLocalDate().isBefore(KstClock.now().toLocalDate())
                && !snapshot.quotes().isEmpty();
        return SharedSnapshotResponse.of(snapshot, shared);
    }

    // GRAPH·COMPARE의 선이 쓴다. 하루 안의 두 시각 사이에 저장된 종목별 등락률을 한 번에 준다.
    @GetMapping("/quotes/day-flow")
    public ResponseEntity<DayFlow> findDayFlow(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        DayFlow flow = dayFlowService.findOverseas(MARKET, from, to);
        return SharedSnapshotResponse.of(flow, flow.isCompleteUntil(to));
    }

    @GetMapping("/quotes/snapshots")
    public List<LocalDateTime> findSnapshotTimes() {
        return quoteService.findSnapshotTimes(MARKET);
    }

    @GetMapping("/quotes/previous-trading-day")
    public LocalDate findPreviousTradingDay(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return quoteService.findPreviousTradingDay(MARKET, date);
    }

    @GetMapping("/index-closes")
    public List<IndexClose> findIndexCloses(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return indexCloseService.findCloses(INDEX_MARKET, from, to);
    }

    @GetMapping("/index-quotes")
    public List<IndexQuote> findIndexQuotes(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return indexQuoteService.findQuotes(INDEX_MARKET, date);
    }

    @GetMapping("/classifications")
    public Map<String, Classification> findClassifications(@RequestParam(defaultValue = "MARKETRY") Source source) {
        if (source == Source.MARKETRY) {
            Map<String, Classification> published =
                    publishedClassifications.findClassifications(ClassificationMarket.TAIWAN);
            if (!published.isEmpty()) {
                return published;
            }
        }
        return stocks.all().stream().collect(Collectors.toMap(TaiwanStocks.Stock::code, stock -> {
            List<String> path = pathOf(stock, source);
            return new Classification(
                    path.get(0), path.size() > 1 ? path.get(1) : null, path.size() > 2 ? path.get(2) : null);
        }));
    }

    @GetMapping("/categories")
    public List<Category> findCategories(@RequestParam(defaultValue = "MARKETRY") Source source) {
        if (source == Source.MARKETRY) {
            List<Category> published = publishedClassifications.findCategories(ClassificationMarket.TAIWAN);
            if (!published.isEmpty()) {
                return published;
            }
        }
        // 앞 단계가 먼저 오게 정렬해야 부모의 번호를 먼저 정할 수 있다.
        List<List<String>> paths = stocks.all().stream()
                .map(stock -> pathOf(stock, source))
                .flatMap(path -> IntStream.rangeClosed(1, path.size()).mapToObj(size -> path.subList(0, size)))
                .distinct()
                .sorted(Comparator.comparing(path -> String.join("\u0000", path)))
                .toList();
        Map<List<String>, Long> idByPath = new HashMap<>();
        List<Category> categories = new ArrayList<>();
        for (List<String> path : paths) {
            long id = idByPath.size() + 1L;
            idByPath.put(path, id);
            categories.add(new Category(
                    id, idByPath.get(path.subList(0, path.size() - 1)), path.get(path.size() - 1), null, null));
        }
        return categories;
    }

    private static List<String> pathOf(TaiwanStocks.Stock stock, Source source) {
        return source == Source.EXCHANGE
                ? List.of(stock.industry())
                : Stream.of(stock.marketryGroup(), stock.marketryIndustry(), stock.marketrySubIndustry())
                        .filter(Objects::nonNull)
                        .toList();
    }

    public enum Source {
        MARKETRY,
        EXCHANGE
    }

    // 설정창 맨 아래 "업데이트" 시각 — MARKETRY 분류를 마지막으로 올리거나 되돌린 시각(없으면 null).
    @GetMapping("/classification-published-at")
    public PublishedAt findClassificationPublishedAt() {
        return new PublishedAt(publishedClassifications
                .findPublishedAt(ClassificationMarket.TAIWAN)
                .orElse(null));
    }

    public record PublishedAt(LocalDateTime publishedAt) {}

    /** 화면에 보이는 시가총액 상위 종목. 시세·분류는 전 종목을 그대로 받는다. */
    @GetMapping("/stocks")
    public List<StockInfo> findStocks() {
        return stocks.top().stream()
                .map(stock -> new StockInfo(stock.code(), stock.name(), stock.listing(), stock.industry()))
                .toList();
    }

    public record StockInfo(String symbol, String name, TaiwanStocks.Listing listing, String industry) {}

    @GetMapping("/stock-names")
    public Map<String, String> findStockNames() {
        return stocks.all().stream().collect(Collectors.toMap(TaiwanStocks.Stock::code, TaiwanStocks.Stock::nameKo));
    }
}
