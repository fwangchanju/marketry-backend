package kr.co.marketry.common.util;

import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;

/**
 * 누구에게나 같은 지난 시각 응답과 일정표에 붙이는 보관 표시. 서버 앞(Cloudflare)이 지난 시각은 10분, 일정표는 1분 동안 보관해 같은 시각을 다시 요청하면 이 서버까지
 * 오지 않게 한다. 브라우저는 보관하지 않는다(max-age=0). 최신 시세·빈 응답·사람마다 다른 응답에는 붙이지 않는다.
 */
public final class SharedSnapshotResponse {
    public static final Duration EDGE_CACHE_DURATION = Duration.ofMinutes(10);

    private SharedSnapshotResponse() {}

    public static <T> ResponseEntity<T> of(T body, boolean shared) {
        if (!shared) {
            return ResponseEntity.ok(body);
        }
        return of(body, EDGE_CACHE_DURATION);
    }

    public static <T> ResponseEntity<T> of(T body, Duration edgeCacheDuration) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ZERO)
                        .sMaxAge(edgeCacheDuration)
                        .cachePublic())
                .body(body);
    }
}
