package kr.co.marketry.domain.notification.controller;

import java.time.LocalDateTime;
import java.util.Map;
import kr.co.marketry.domain.notification.service.TelegramImageLegacySettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/map/telegram-image-setting")
@RequiredArgsConstructor
public class CaptureTelegramImageSettingController {
    // 응답 모양은 예전 텔레그램 설정 표 시절과 같다(values·updatedAt). 값은 DEFAULT 페이지의 MARKETRY 기본값이다.
    public record Response(Map<String, Object> values, LocalDateTime updatedAt) {}

    private final TelegramImageLegacySettingService service;

    // X-Capture-Token은 인증 필터가 검증하며 읽기 요청에만 허용한다.
    @GetMapping
    public ResponseEntity<Response> find(@RequestHeader(value = "X-Capture-Token", required = false) String token) {
        var legacy = token == null ? null : service.findForCapture();
        Response response = token == null || legacy == null
                ? new Response(null, null)
                : new Response(
                        Map.of("preferences", legacy.preferences(), "excludedSectors", legacy.excludedSectors()), null);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }
}
