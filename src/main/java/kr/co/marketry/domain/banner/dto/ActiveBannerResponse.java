package kr.co.marketry.domain.banner.dto;

import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.banner.enums.BannerType;

/**
 * 게재 중인 배너. 화면은 banners를 받아 서버 시각과 전환 간격으로 지금 보일 배너를 직접 고른다.
 * id부터 textBold까지는 지금 보일 배너 하나로, 새 화면 전에 열어 둔 페이지가 쓴다.
 */
public record ActiveBannerResponse(
        boolean active,
        Long id,
        BannerType type,
        String title,
        String text,
        String linkUrl,
        String imageUrl,
        String imageContentType,
        LocalDateTime nextRefreshAt,
        int textScalePercent,
        boolean textBold,
        List<Item> banners,
        int intervalSeconds,
        long serverTimeMillis,
        Long nextChangeAtMillis) {

    public record Item(Long id, BannerType type, String title, String text, String linkUrl, String imageUrl) {}
}
