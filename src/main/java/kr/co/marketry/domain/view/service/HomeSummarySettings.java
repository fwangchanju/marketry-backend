package kr.co.marketry.domain.view.service;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.view.enums.AverageMode;
import kr.co.marketry.domain.view.service.HomeSummaryCalculator.RatedStock;
import kr.co.marketry.domain.view.service.HomeSummaryCalculator.ValueRange;

/** HOME이 쓰는 DEFAULT 설정(관리 기본값의 MARKETRY 묶음). 저장한 기본값이 없을 때의 값은 프론트의 settingDefaults.ts·snapshotMarketValue.ts와 같다. */
record HomeSummarySettings(Map<String, Object> marketry) {
    private static final String PROFILE = "marketry";
    private static final String AVERAGE_KEY = "avgChangeRateUseSimple";
    private static final String BOX_SIZE_KEY = "boxSizeMarketCapRatio";
    private static final int DEFAULT_BOX_SIZE_RATIO = 40;
    private static final String MIN_KEY = "tierRangeMinValue";
    private static final String MAX_KEY = "tierRangeMaxValue";
    // 지도 링크의 저장 이름은 옛 이름 그대로다.
    private static final String LINKS_KEY = "sectorTags";
    private static final BigDecimal DEFAULT_KOREA_MIN = new BigDecimal("500000000000");
    // 해외의 시가총액 범위는 금액이 아니라 순위다. 500은 화면의 종목 전체다.
    private static final List<Integer> RANK_STEPS = List.of(500, 300, 200, 100, 50);
    private static final int ALL_RANK = 500;
    private static final int DEFAULT_RANK = 200;

    static HomeSummarySettings from(Map<String, Object> defaults) {
        if (defaults.get(PROFILE) instanceof Map<?, ?> settings) {
            @SuppressWarnings("unchecked")
            Map<String, Object> marketry = (Map<String, Object>) settings;
            return new HomeSummarySettings(marketry);
        }
        return new HomeSummarySettings(Map.of());
    }

    AverageMode averageMode() {
        return Boolean.TRUE.equals(marketry.get(AVERAGE_KEY)) ? AverageMode.SIMPLE : AverageMode.WEIGHTED;
    }

    /** MAP의 박스 크기(0은 같은 크기, 100은 시가총액 비례). 네 국가가 같은 값을 쓴다. */
    int boxSizeRatio() {
        return marketry.get(BOX_SIZE_KEY) instanceof Number ratio ? ratio.intValue() : DEFAULT_BOX_SIZE_RATIO;
    }

    /** 그룹 이름별 MAP 링크 번호. 링크는 그룹의 고정 이름표로 저장되어 있다. 링크가 없는 그룹은 넣지 않는다. */
    Map<String, Integer> linkByGroup(ClassificationMarket market, Map<String, String> stableKeyByGroup) {
        Map<String, Integer> links = new HashMap<>();
        if (marketry.get(market.name().toLowerCase(Locale.ROOT) + "." + LINKS_KEY) instanceof Map<?, ?> stored) {
            stableKeyByGroup.forEach((name, stableKey) -> {
                if (stored.get(stableKey) instanceof Number link) {
                    links.put(name, link.intValue());
                }
            });
        }
        return links;
    }

    ValueRange koreaRange() {
        BigDecimal min = toNumber(marketry.get(MIN_KEY));
        return new ValueRange(min == null ? DEFAULT_KOREA_MIN : min, toNumber(marketry.get(MAX_KEY)));
    }

    ValueRange overseasRange(ClassificationMarket market, Collection<List<RatedStock>> stocksOfGroups) {
        String prefix = market.name().toLowerCase(Locale.ROOT) + ".";
        Integer storedCount = toRank(marketry.get(prefix + MIN_KEY));
        int count = storedCount == null ? DEFAULT_RANK : storedCount;
        Integer storedSkip = toRank(marketry.get(prefix + MAX_KEY));
        Integer skip = storedSkip != null && storedSkip < count ? storedSkip : null;
        ValueRange range = HomeSummaryCalculator.createRankRange(stocksOfGroups, count, skip);
        return count == ALL_RANK ? new ValueRange(BigDecimal.ZERO, range.max()) : range;
    }

    private static BigDecimal toNumber(Object value) {
        return value instanceof Number number ? new BigDecimal(number.toString()) : null;
    }

    // 금액으로 저장한 옛 값은 순위 칸에 없으므로 저장하지 않은 것으로 본다.
    private static Integer toRank(Object value) {
        return value instanceof Number number && RANK_STEPS.contains(number.intValue()) ? number.intValue() : null;
    }
}
