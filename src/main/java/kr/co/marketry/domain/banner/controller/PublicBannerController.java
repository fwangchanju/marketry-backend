package kr.co.marketry.domain.banner.controller;

import java.time.Duration;
import kr.co.marketry.domain.banner.dto.ActiveBannerResponse;
import kr.co.marketry.domain.banner.service.BannerCampaignService;
import kr.co.marketry.domain.banner.service.BannerCampaignService.ImagePayload;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/banners")
@RequiredArgsConstructor
public class PublicBannerController {

    private static final Duration VERSIONED_IMAGE_CACHE_DURATION = Duration.ofDays(30);
    private static final Duration UNVERSIONED_IMAGE_CACHE_DURATION = Duration.ofMinutes(1);

    private final BannerCampaignService service;

    @GetMapping("/active")
    public ResponseEntity<ActiveBannerResponse> active() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.active());
    }

    @GetMapping("/{id}/image")
    public ResponseEntity<byte[]> image(
            @PathVariable long id, @RequestParam(name = "v", required = false) Long version) {
        ImagePayload image = service.publicImage(id);
        // 배너를 고치면 그림 주소의 v가 바뀌므로, v가 있는 주소는 오래 보관해도 새 그림이 바로 보인다.
        Duration cacheDuration = version == null ? UNVERSIONED_IMAGE_CACHE_DURATION : VERSIONED_IMAGE_CACHE_DURATION;
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.maxAge(cacheDuration).cachePublic())
                .header("X-Content-Type-Options", "nosniff")
                .body(image.bytes());
    }
}
