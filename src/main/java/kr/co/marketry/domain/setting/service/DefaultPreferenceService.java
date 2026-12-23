package kr.co.marketry.domain.setting.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Set;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.setting.entity.DefaultPreference;
import kr.co.marketry.domain.setting.repository.DefaultPreferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DefaultPreferenceService {
    // MODE별 기본값(marketry·exchange·mine)과 MODE와 상관없는 공통 값(common). 옛 일본·미국 지도 기본값(japan·usa)은 2026-12-13에 지웠다.
    private static final Set<String> PROFILES = Set.of("marketry", "exchange", "mine", "common");
    // 국가별로 따로 두는 시가총액 범위 — MODE 기본값 안에 "국가.tierRangeMinValue"처럼 둔다. 한국은 앞머리 없는 옛 이름 그대로다.
    private static final Set<String> TIER_MARKETS = Set.of("taiwan", "japan", "usa");
    private static final Set<String> TIER_VALUE_KEYS = Set.of("tierRangeMinValue", "tierRangeMaxValue");
    // 지도 태그 — 업종 이름표와 태그 번호가 국가마다 달라 MODE 기본값 안에 "국가.sectorTags"로 국가별로 둔다.
    // 기본값은 MARKETRY·거래소만 갖는다(내 기준은 각자 만든 분류에 붙인다). 태그 번호는 화면의 색 다섯 개(0~4)다.
    private static final Set<String> TAG_MARKETS = Set.of("korea", "japan", "taiwan", "usa");
    private static final String SECTOR_TAGS_KEY = "sectorTags";
    private static final int SECTOR_TAG_COUNT = 5;
    // 공통 설정 탭의 값(종목 정보·종목 차트 여는 방식).
    private static final Set<String> STOCK_CHART_TRIGGERS = Set.of("rightClick", "click", "doubleClick");
    private static final Set<String> PROFILE_KEYS = Set.of(
            "avgChangeRateUseSimple",
            "boxSizeMarketCapRatio",
            "strongIndustryColor",
            "sectorFilterEnabled",
            "sectorLevelEnabled",
            "selectedMaxDepth",
            "activeDepthMetric",
            "depthMetricEnabled",
            "depthMetricMinIndex",
            "depthMetricMaxIndex",
            "topPickDepth",
            "topPickCount",
            "topPickEnabled",
            "stockLabelModeIndex",
            "stockLabelEnabled",
            "decimalPlacesIndex",
            "colorCustomOn",
            // 그룹명 앞 링크 아이콘 켜기·끄기(지도 링크 팝업의 스위치, 2026-12-23).
            "sectorLinkIconEnabled",
            "tierRangeMinIndex",
            "tierRangeMaxIndex",
            "tierRangeMinValue",
            "tierRangeMaxValue",
            "excludedSectorKeys",
            "excludedSectorNames");
    private static final Set<String> BOOLEAN_KEYS = Set.of(
            "avgChangeRateUseSimple",
            "sectorFilterEnabled",
            "sectorLevelEnabled",
            "depthMetricEnabled",
            "topPickEnabled",
            "stockLabelEnabled",
            "colorCustomOn",
            "sectorLinkIconEnabled");
    private static final Set<String> LIST_KEYS = Set.of("excludedSectorKeys", "excludedSectorNames");
    private static final Set<String> METRICS =
            Set.of("weightedAvgChangeRate", "simpleAvgChangeRate", "upDownCount", "marketValue", "avgChangeRate");
    private final DefaultPreferenceRepository repository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Map<String, Object> find() {
        return repository.findById(1L).map(value -> parse(value.getPayload())).orElseGet(Map::of);
    }

    @Transactional
    public Map<String, Object> update(Map<String, Object> payload) {
        if (payload == null || payload.keySet().stream().anyMatch(key -> !PROFILES.contains(key))) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT);
        }
        for (String profile : payload.keySet()) validateProfile(profile, payload.get(profile));
        String json = write(payload);
        if (json.length() > 100_000) throw new BadRequestException(ErrorCode.INVALID_INPUT);
        DefaultPreference preference = repository.findById(1L).orElseGet(DefaultPreference::create);
        preference.update(json);
        repository.save(preference);
        return payload;
    }

    private void validateProfile(String profile, Object value) {
        if (!(value instanceof Map<?, ?> settings)) throw new BadRequestException(ErrorCode.INVALID_INPUT);
        if (profile.equals("common")) {
            for (Object key : settings.keySet()) {
                if (!(key instanceof String name)) throw new BadRequestException(ErrorCode.INVALID_INPUT);
                Object item = settings.get(name);
                boolean valid =
                        switch (name) {
                            case "stockChartTrigger" ->
                                item instanceof String trigger && STOCK_CHART_TRIGGERS.contains(trigger);
                            case "stockPopupOnHover" -> item instanceof Boolean;
                            default -> false;
                        };
                if (!valid) throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
            return;
        }
        for (Object key : settings.keySet()) {
            if (!(key instanceof String name)) throw new BadRequestException(ErrorCode.INVALID_INPUT);
            String marketTierKey = marketTierKey(name);
            if (marketTierKey != null) {
                validateValue(marketTierKey, settings.get(name));
                continue;
            }
            if (isMarketSectorTagsKey(name)) {
                if (profile.equals("mine")) throw new BadRequestException(ErrorCode.INVALID_INPUT);
                validateSectorTags(settings.get(name));
                continue;
            }
            if (!PROFILE_KEYS.contains(name)) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
            // 그룹 제외는 기본값이 없다(내 기준은 자기 분류 데이터에 둔다).
            if ((profile.equals("mine") && LIST_KEYS.contains(name))
                    || (profile.equals("marketry") && name.equals("excludedSectorNames"))
                    || (profile.equals("exchange") && name.equals("excludedSectorKeys"))) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
            validateValue(name, settings.get(name));
        }
    }

    // "japan.tierRangeMinValue" → "tierRangeMinValue". 국가별 시가총액 이름이 아니면 null.
    private String marketTierKey(String name) {
        int dot = name.indexOf('.');
        if (dot < 0) return null;
        String market = name.substring(0, dot);
        String item = name.substring(dot + 1);
        return TIER_MARKETS.contains(market) && TIER_VALUE_KEYS.contains(item) ? item : null;
    }

    // "korea.sectorTags"처럼 국가별 태그 이름인지 확인한다.
    private boolean isMarketSectorTagsKey(String name) {
        int dot = name.indexOf('.');
        if (dot < 0) return false;
        return TAG_MARKETS.contains(name.substring(0, dot))
                && name.substring(dot + 1).equals(SECTOR_TAGS_KEY);
    }

    // 업종 고정 이름표 → 태그 번호(0~4). 값은 화면의 태그 색 다섯 개 범위만 받는다.
    private void validateSectorTags(Object value) {
        if (!(value instanceof Map<?, ?> tags)) throw new BadRequestException(ErrorCode.INVALID_INPUT);
        for (Map.Entry<?, ?> tag : tags.entrySet()) {
            if (!(tag.getKey() instanceof String key) || key.isBlank()) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
            if (!(tag.getValue() instanceof Integer number) || number < 0 || number >= SECTOR_TAG_COUNT) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
        }
    }

    private void validateValue(String key, Object value) {
        if (BOOLEAN_KEYS.contains(key)) {
            if (!(value instanceof Boolean)) throw new BadRequestException(ErrorCode.INVALID_INPUT);
            return;
        }
        if (LIST_KEYS.contains(key)) {
            if (!(value instanceof java.util.List<?> list)
                    || list.stream().anyMatch(item -> !(item instanceof String text) || text.isBlank())) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
            return;
        }
        if (key.equals("strongIndustryColor")) {
            if (!(value instanceof String color) || !color.matches("#[0-9a-fA-F]{6}")) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
            return;
        }
        if (key.equals("activeDepthMetric")) {
            if (value != null && (!(value instanceof String metric) || !METRICS.contains(metric))) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
            return;
        }
        if (key.equals("tierRangeMaxValue")) {
            if (value != null && !isNumberInRange(value, 0, 1_000_000_000_000_000d, false)) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
            return;
        }
        if (key.equals("selectedMaxDepth") || key.equals("maxDepth")) {
            if (value != null && !isNumberInRange(value, 1, 3, true)) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT);
            }
            return;
        }
        double min =
                switch (key) {
                    case "tierRangeMinIndex", "tierRangeMaxIndex" -> -1;
                    case "tierRangeMinValue",
                            "boxSizeMarketCapRatio",
                            "depthMetricMinIndex",
                            "depthMetricMaxIndex",
                            "topPickDepth",
                            "topPickCount",
                            "stockLabelModeIndex",
                            "decimalPlaces",
                            "decimalPlacesIndex" -> 0;
                    default -> Double.NaN;
                };
        double max =
                switch (key) {
                    case "tierRangeMinIndex", "tierRangeMaxIndex" -> 100;
                    case "tierRangeMinValue" -> 1_000_000_000_000_000d;
                    case "boxSizeMarketCapRatio" -> 100;
                    case "depthMetricMinIndex", "depthMetricMaxIndex", "topPickDepth" -> 2;
                    case "topPickCount" -> 3;
                    case "stockLabelModeIndex" -> 3;
                    case "decimalPlaces", "decimalPlacesIndex" -> 2;
                    default -> Double.NaN;
                };
        if (Double.isNaN(min) || !isNumberInRange(value, min, max, true)) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT);
        }
    }

    private boolean isNumberInRange(Object value, double min, double max, boolean integer) {
        if (!(value instanceof Number number)) return false;
        double numericValue = number.doubleValue();
        return Double.isFinite(numericValue)
                && numericValue >= min
                && numericValue <= max
                && (!integer || numericValue == Math.rint(numericValue));
    }

    private Map<String, Object> parse(String payload) {
        try {
            return objectMapper.readValue(payload, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, exception);
        }
    }

    private String write(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, exception);
        }
    }
}
