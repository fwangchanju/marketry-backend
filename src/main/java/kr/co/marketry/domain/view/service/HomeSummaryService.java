package kr.co.marketry.domain.view.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.setting.service.DefaultPreferenceService;
import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse.Indicator;
import kr.co.marketry.domain.stock.service.OvernightIndicatorService;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeIndicator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * HOME의 국가 네 칸과 간밤 해외 지표를 요약 하나로 만든다. 누구에게나 같은 값이라 1분 동안 메모리에 두고, 그 사이 여러 사람이 열어도 한 번만 계산한다.
 *
 * <p>시세 시각이 그대로일 때만 다시 쓰는 방식은 쓰지 않는다. 대만은 같은 시각 칸을 다음 회차가 덮어써 시각만으로는 값이 바뀐 것을 알 수 없다.
 */
@Service
@RequiredArgsConstructor
public class HomeSummaryService {
    private static final String SUMMARY_KEY = "home";
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);
    private static final int RATE_SCALE = 6;

    private final DefaultPreferenceService defaultPreferenceService;
    private final KoreaHomeMarketReader koreaReader;
    private final OverseasHomeMarketReader overseasReader;
    private final OvernightIndicatorService overnightIndicatorService;
    private final Cache<String, HomeSummaryResponse> cache =
            Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(1)).build();

    public HomeSummaryResponse getSummary() {
        return cache.get(SUMMARY_KEY, key -> createSummary(KstClock.now()));
    }

    private HomeSummaryResponse createSummary(LocalDateTime now) {
        HomeSummarySettings settings = HomeSummarySettings.from(defaultPreferenceService.find());
        return new HomeSummaryResponse(
                List.of(
                        koreaReader.read(settings, now),
                        overseasReader.read(ClassificationMarket.JAPAN, settings, now),
                        overseasReader.read(ClassificationMarket.USA, settings, now),
                        overseasReader.read(ClassificationMarket.TAIWAN, settings, now)),
                overnightIndicatorService.findLatest().indicators().stream()
                        .filter(indicator -> indicator.previousClose() != null)
                        .map(HomeSummaryService::toHomeIndicator)
                        .toList());
    }

    private static HomeIndicator toHomeIndicator(Indicator indicator) {
        BigDecimal previousClose = indicator.previousClose();
        return new HomeIndicator(
                indicator.code(),
                indicator
                        .price()
                        .subtract(previousClose)
                        .multiply(PERCENT)
                        .divide(previousClose, RATE_SCALE, RoundingMode.HALF_UP));
    }
}
