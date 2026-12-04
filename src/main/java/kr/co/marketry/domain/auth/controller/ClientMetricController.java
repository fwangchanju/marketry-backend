package kr.co.marketry.domain.auth.controller;

import java.util.Arrays;
import java.util.Set;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.auth.dto.ClientMetricEventRequest;
import kr.co.marketry.domain.auth.repository.AdminDashboardMetricRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/metrics/client-events")
@RequiredArgsConstructor
public class ClientMetricController {
    // SECTOR·STOCK은 2026-12-04부터 따로 센다(소유자가 운영 DB 허용 값을 먼저 넓혔다). CUSTOM은 옛 /custom 주소와 그 전 기록용으로 남긴다.
    private static final String[] PAGES = {"HOME", "MAP", "GRAPH", "SECTOR", "STOCK", "CUSTOM", "CHART"};
    private static final Set<String> TYPES = Set.of("PAGE_LOAD", "CLIENT_ERROR", "MAP_MOBILE_CAPTURE", "PC_CAPTURE");
    private final AdminDashboardMetricRepository repository;

    @PostMapping
    public ResponseEntity<Void> record(@RequestBody ClientMetricEventRequest event) {
        if (event == null
                || event.page() == null
                || event.type() == null
                || !Arrays.asList(PAGES).contains(event.page())
                || !TYPES.contains(event.type())
                || ((event.type().equals("PAGE_LOAD")
                                || event.type().equals("MAP_MOBILE_CAPTURE")
                                || event.type().equals("PC_CAPTURE"))
                        && (event.durationMs() == null || event.durationMs() < 0 || event.durationMs() > 120_000))
                || (event.type().equals("CLIENT_ERROR") && event.durationMs() != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "측정 정보가 올바르지 않습니다.");
        }
        repository.record(KstClock.now().toLocalDate(), event);
        return ResponseEntity.noContent().build();
    }
}
