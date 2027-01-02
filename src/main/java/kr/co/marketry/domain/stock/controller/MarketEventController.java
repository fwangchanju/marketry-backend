package kr.co.marketry.domain.stock.controller;

import java.time.Duration;
import java.time.LocalDate;
import kr.co.marketry.common.util.SharedSnapshotResponse;
import kr.co.marketry.domain.stock.dto.MarketEventResponse;
import kr.co.marketry.domain.stock.service.MarketEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping("/api/market-events")
@RestController
@RequiredArgsConstructor
public class MarketEventController {
    private static final Duration EDGE_CACHE_DURATION = Duration.ofMinutes(1);

    private final MarketEventService marketEventService;

    /** 일정표. 날짜를 주지 않으면 2026년부터 내년 말까지 아는 것을 모두 준다. 발표 숫자가 들어오면 바로 보이게 서버 앞에는 1분만 보관한다. */
    @GetMapping
    public ResponseEntity<MarketEventResponse> getEvents(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return SharedSnapshotResponse.of(marketEventService.getEvents(from, to), EDGE_CACHE_DURATION);
    }
}
