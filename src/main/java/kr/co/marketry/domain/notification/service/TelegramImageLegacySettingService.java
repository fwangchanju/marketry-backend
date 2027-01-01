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
import kr.co.marketry.domain.mine.entity.MineGroup;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineGroupRepository;
import kr.co.marketry.domain.notification.properties.MarketryProperties;
import kr.co.marketry.domain.setting.dto.MarketValueTierItem;
import kr.co.marketry.domain.setting.repository.DefaultPreferenceRepository;
import kr.co.marketry.domain.setting.service.MarketValueTierThresholdService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 렌더러가 텔레그램 이미지를 그릴 때 쓰는 MARKETRY 기본값과 제외 업종, 시가총액 구간을 읽는다. */
@Service
@RequiredArgsConstructor
public class TelegramImageLegacySettingService {
    /** 지도 태그 — 기본값에는 국가 이름을 붙여 두고, 발송값에는 다른 항목처럼 이름만 쓴다. */
    private static final String DEFAULT_GROUP_TAGS_KEY = "korea.sectorTags";

    private static final String GROUP_TAGS_ITEM = "sectorTags";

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

    private final DefaultPreferenceRepository defaultPreferences;
    private final MineGroupRepository groups;
    private final MarketValueTierThresholdService tiers;
    private final MarketryProperties properties;
    private final ObjectMapper objectMapper;

    public record Response(
            Map<String, Object> preferences, List<List<Object>> excludedSectors, List<MarketValueTierItem> tiers) {}

    /** 텔레그램 렌더러에는 소유자 개인값을 섞지 않고 MARKETRY 기본값만 제공한다. */
    @Transactional(readOnly = true)
    public Response findForCapture() {
        Long ownerId = properties.ownerUserId();
        Long publishedId = properties.publishedUserId();
        Map<String, Object> defaultPayload = defaultPreferences
                .findById(1L)
                .map(preference -> parse(preference.getPayload()))
                .orElseGet(Map::of);
        Map<String, Object> marketryDefaults = defaultPayload.get("marketry") instanceof Map<?, ?> map
                ? objectMapper.convertValue(map, new TypeReference<>() {})
                : Map.of();
        List<MineGroup> all = publishedId == null
                ? List.of()
                : groups.findAllByUserIdAndMarket(publishedId, ClassificationMarket.KOREA);
        Map<Long, MineGroup> byId = new HashMap<>();
        all.forEach(group -> byId.put(group.getId(), group));
        Object configuredKeys = marketryDefaults.get("excludedSectorKeys");
        Set<String> excludedKeys = configuredKeys instanceof List<?> list
                ? list.stream()
                        .filter(String.class::isInstance)
                        .map(String.class::cast)
                        .collect(java.util.stream.Collectors.toSet())
                : Set.of();
        List<List<Object>> excluded = all.stream()
                .filter(group -> excludedKeys.contains(group.getStableKey().toString())
                        || (!(configuredKeys instanceof List<?>) && group.isExcluded()))
                .map(group -> {
                    List<String> names = new ArrayList<>();
                    MineGroup current = group;
                    while (current != null && names.size() <= all.size()) {
                        names.add(current.getName());
                        current = byId.get(current.getParentId());
                    }
                    Collections.reverse(names);
                    return List.<Object>of(group.getStableKey().toString(), String.join(" > ", names));
                })
                .toList();
        List<MarketValueTierItem> ownerTiers =
                ownerId == null ? tiers.getDefaultValueTiers() : tiers.getValueTiers(ownerId);
        Map<String, Object> imagePreferences = new HashMap<>();
        marketryDefaults.forEach((key, value) -> {
            if (IMAGE_ITEMS.contains(key)) imagePreferences.put(key, value);
        });
        // 지도 태그는 기본값에 "korea.sectorTags"로 두고 발송값에는 다른 항목처럼 이름만 "sectorTags"로 보낸다.
        Object sectorTags = marketryDefaults.get(DEFAULT_GROUP_TAGS_KEY);
        if (sectorTags != null) imagePreferences.put(GROUP_TAGS_ITEM, sectorTags);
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
