package kr.co.marketry.domain.notification.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.custom.dto.CustomValueTierItem;
import kr.co.marketry.domain.custom.entity.CustomSector;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import kr.co.marketry.domain.custom.repository.CustomSectorRepository;
import kr.co.marketry.domain.custom.repository.DefaultPreferenceRepository;
import kr.co.marketry.domain.custom.repository.UserPreferenceRepository;
import kr.co.marketry.domain.custom.service.CustomValueTierThresholdService;
import kr.co.marketry.domain.notification.properties.MarketryProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 저장된 발송값이 없을 때 렌더러가 사용하던 소유자 설정과 MARKETRY 제외 업종을 읽는다. */
@Service
@RequiredArgsConstructor
public class TelegramImageLegacySettingService {
    /** 한국 MARKETRY 저장 이름의 앞머리(화면의 저장 이름 규칙 시장.모드.항목, 2026-12-07). */
    private static final String MARKETRY_PREFIX = "korea.marketry.";

    /** 지도 태그 — 기본값에는 국가 이름을 붙여 두고, 발송값에는 다른 항목처럼 이름만 쓴다. */
    private static final String DEFAULT_SECTOR_TAGS_KEY = "korea.sectorTags";

    private static final String SECTOR_TAGS_ITEM = "sectorTags";

    /** 텔레그램 이미지에 쓰는 항목 이름. 관리 기본값과 같은 항목 이름이다. */
    private static final Set<String> IMAGE_ITEMS = Set.of(
            "tierRangeMinIndex",
            "tierRangeMaxIndex",
            "tierRangeMinValue",
            "tierRangeMaxValue",
            "sectorFilterEnabled",
            "sectorLevelEnabled",
            "selectedMaxDepth",
            "activeDepthMetric",
            "depthMetricEnabled",
            "depthMetricMinIndex",
            "depthMetricMaxIndex",
            "boxSizeMarketCapRatio",
            "stockLabelModeIndex",
            "stockLabelEnabled",
            "decimalPlacesIndex",
            "strongIndustryColor",
            "topPickDepth",
            "topPickCount",
            "topPickEnabled",
            "sectorLinkIconEnabled");

    private final UserPreferenceRepository preferences;
    private final DefaultPreferenceRepository defaultPreferences;
    private final CustomSectorRepository sectors;
    private final CustomValueTierThresholdService tiers;
    private final MarketryProperties properties;
    private final ObjectMapper objectMapper;

    public record Response(
            Map<String, Object> preferences, List<List<Object>> excludedSectors, List<CustomValueTierItem> tiers) {}

    @Transactional(readOnly = true)
    public Response find() {
        return find(false);
    }

    /** 텔레그램 렌더러에는 소유자 개인값을 섞지 않고 MARKETRY 기본값만 제공한다. */
    @Transactional(readOnly = true)
    public Response findForCapture() {
        return find(true);
    }

    private Response find(boolean useDefaults) {
        Long ownerId = properties.ownerUserId();
        Long publishedId = properties.publishedUserId();
        Map<String, Object> stored = useDefaults || ownerId == null
                ? Map.of()
                : preferences
                        .findById(ownerId)
                        .map(preference -> parse(preference.getPayload()))
                        .orElseGet(Map::of);
        Map<String, Object> defaultPayload = useDefaults
                ? defaultPreferences
                        .findById(1L)
                        .map(preference -> parse(preference.getPayload()))
                        .orElseGet(Map::of)
                : Map.of();
        Map<String, Object> marketryDefaults = defaultPayload.get("marketry") instanceof Map<?, ?> map
                ? objectMapper.convertValue(map, new TypeReference<>() {})
                : Map.of();
        List<CustomSector> all = publishedId == null
                ? List.of()
                : sectors.findAllByUserIdAndMarket(publishedId, ClassificationMarket.KOREA);
        Map<Long, CustomSector> byId = new HashMap<>();
        all.forEach(sector -> byId.put(sector.getId(), sector));
        Object configuredKeys = useDefaults
                ? marketryDefaults.get("excludedSectorKeys")
                : stored.get(MARKETRY_PREFIX + "excludedSectorKeys");
        Set<String> excludedKeys = configuredKeys instanceof List<?> list
                ? list.stream()
                        .filter(String.class::isInstance)
                        .map(String.class::cast)
                        .collect(java.util.stream.Collectors.toSet())
                : Set.of();
        List<List<Object>> excluded = all.stream()
                .filter(sector -> excludedKeys.contains(sector.getStableKey().toString())
                        || (!(configuredKeys instanceof List<?>) && sector.isExcluded()))
                .map(sector -> {
                    List<String> names = new ArrayList<>();
                    CustomSector current = sector;
                    while (current != null && names.size() <= all.size()) {
                        names.add(current.getName());
                        current = byId.get(current.getParentId());
                    }
                    Collections.reverse(names);
                    return List.<Object>of(sector.getStableKey().toString(), String.join(" > ", names));
                })
                .toList();
        List<CustomValueTierItem> ownerTiers =
                ownerId == null ? tiers.getDefaultValueTiers() : tiers.getValueTiers(ownerId);
        // 기본값(렌더러)은 항목 이름으로, 소유자 저장값(관리 화면)은 저장 이름(korea.marketry.항목) 그대로 돌려준다.
        Map<String, Object> imagePreferences = new HashMap<>();
        if (useDefaults) {
            marketryDefaults.forEach((key, value) -> {
                if (IMAGE_ITEMS.contains(key)) imagePreferences.put(key, value);
            });
        } else {
            IMAGE_ITEMS.forEach(item -> {
                String key = MARKETRY_PREFIX + item;
                if (stored.containsKey(key)) imagePreferences.put(key, stored.get(key));
            });
        }
        // 지도 태그는 기본값에 "korea.sectorTags"로 두고 발송값에는 다른 항목처럼 이름만 "sectorTags"로 보낸다.
        Object sectorTags = useDefaults
                ? marketryDefaults.get(DEFAULT_SECTOR_TAGS_KEY)
                : stored.get(MARKETRY_PREFIX + SECTOR_TAGS_ITEM);
        if (sectorTags != null) imagePreferences.put(SECTOR_TAGS_ITEM, sectorTags);
        return new Response(imagePreferences, excluded, ownerTiers);
    }

    private Map<String, Object> parse(String payload) {
        try {
            return objectMapper.readValue(payload, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, e);
        }
    }
}
