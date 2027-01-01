package kr.co.marketry.domain.view.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import org.springframework.stereotype.Component;

/**
 * 한 달 가운데 이미 마감한 날들의 대분류 등락률. 한 달치 시세를 1분마다 다시 읽지 않도록 10분 동안 둔다. 분류를 고치거나 지난 종가를 바로잡으면
 * 늦어도 그 안에 반영된다(지난 시각 지도를 Cloudflare가 보관하는 시간과 같다).
 */
@Component
class HomePastRateCache {
    private static final int MAX_ENTRIES = 16;

    private final Cache<Key, List<Map<String, BigDecimal>>> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(10))
            .maximumSize(MAX_ENTRIES)
            .build();

    List<Map<String, BigDecimal>> get(
            ClassificationMarket market,
            List<LocalDateTime> closeTimes,
            HomeSummarySettings settings,
            Supplier<List<Map<String, BigDecimal>>> loader) {
        return cache.get(new Key(market, closeTimes, settings), key -> loader.get());
    }

    private record Key(ClassificationMarket market, List<LocalDateTime> closeTimes, HomeSummarySettings settings) {}
}
