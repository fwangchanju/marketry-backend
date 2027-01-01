package kr.co.marketry.domain.mine.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.mine.dto.MineSnapshotPayload;
import kr.co.marketry.domain.mine.entity.MineGroup;
import kr.co.marketry.domain.mine.entity.MineStockAlias;
import kr.co.marketry.domain.mine.entity.MineStockGroup;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineGroupRepository;
import kr.co.marketry.domain.mine.repository.MineStockAliasRepository;
import kr.co.marketry.domain.mine.repository.MineStockGroupRepository;
import kr.co.marketry.domain.setting.entity.ColorScaleThreshold;
import kr.co.marketry.domain.setting.entity.MarketValueTierThreshold;
import kr.co.marketry.domain.setting.repository.ColorScaleThresholdRepository;
import kr.co.marketry.domain.setting.repository.MarketValueTierThresholdRepository;
import kr.co.marketry.domain.setting.repository.UserPreferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 사용자의 내 기준 데이터 전체를 저장하고 복원한다. */
@Service
@Transactional
@RequiredArgsConstructor
public class MineGroupTreeService {

    private static final int SNAPSHOT_VERSION = 3;
    private static final int LEGACY_SNAPSHOT_VERSION = 2;

    private final MineGroupRepository mineGroupRepository;
    private final MineStockGroupRepository mineStockGroupRepository;
    private final MineStockAliasRepository mineStockAliasRepository;
    private final ColorScaleThresholdRepository colorScaleThresholdRepository;
    private final MarketValueTierThresholdRepository marketValueTierThresholdRepository;
    private final UserPreferenceRepository userPreferenceRepository;
    private final ClassifiableStocks classifiableStocks;
    private final ProtectedGroupService protectedGroupService;
    private final SuspendedStockClassificationService suspendedStockClassificationService;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public String serializeCurrentSnapshot(Long userId, ClassificationMarket market) {
        List<MineSnapshotPayload.Group> groups = mineGroupRepository.findAllByUserIdAndMarket(userId, market).stream()
                .sorted(java.util.Comparator.comparing(MineGroup::getId))
                .map(group -> new MineSnapshotPayload.Group(
                        group.getId(),
                        group.getParentId(),
                        group.getName(),
                        group.getDepth(),
                        group.isExcluded(),
                        group.getStableKey()))
                .toList();
        List<MineSnapshotPayload.StockAssignment> assignments =
                mineStockGroupRepository.findAllByIdUserIdAndMarket(userId, market).stream()
                        .sorted(java.util.Comparator.comparing(MineStockGroup::getStockCode))
                        .map(assignment -> new MineSnapshotPayload.StockAssignment(
                                assignment.getStockCode(), assignment.getGroupId()))
                        .toList();
        if (!market.keepsSettingsInSnapshot()) {
            return toJson(new MineSnapshotPayload(
                    SNAPSHOT_VERSION, groups, assignments, List.of(), List.of(), List.of(), Map.of()));
        }
        List<MineSnapshotPayload.StockAlias> aliases = mineStockAliasRepository.findAllByIdUserId(userId).stream()
                .sorted(java.util.Comparator.comparing(MineStockAlias::getStockCode))
                .map(alias -> new MineSnapshotPayload.StockAlias(alias.getStockCode(), alias.getAlias()))
                .toList();
        List<MineSnapshotPayload.ScaleThreshold> scales = colorScaleThresholdRepository.findAllByUserId(userId).stream()
                .sorted(java.util.Comparator.comparing(ColorScaleThreshold::getThresholdPercent))
                .map(threshold -> new MineSnapshotPayload.ScaleThreshold(
                        threshold.getThresholdPercent(), threshold.getColor(), threshold.getColorLabel()))
                .toList();
        List<MineSnapshotPayload.ValueTierThreshold> tiers =
                marketValueTierThresholdRepository.findAllByUserIdOrderByThresholdValueAsc(userId).stream()
                        .map(threshold -> new MineSnapshotPayload.ValueTierThreshold(
                                threshold.getLabel(), threshold.getThresholdValue(), threshold.isExcludedByDefault()))
                        .toList();
        Map<String, Object> preferences = userPreferenceRepository
                .findById(userId)
                .map(preference -> parsePreferences(preference.getPayload()))
                .orElseGet(Map::of);
        return toJson(
                new MineSnapshotPayload(SNAPSHOT_VERSION, groups, assignments, aliases, scales, tiers, preferences));
    }

    public MineSnapshotPayload parseSnapshot(String snapshotJson) {
        try {
            JsonNode root = objectMapper.readTree(snapshotJson);
            if (root == null
                    || !root.isObject()
                    || !root.has("snapshotVersion")
                    || !isSupportedSnapshotVersion(root.path("snapshotVersion").asInt())) {
                throw new BadRequestException(ErrorCode.SNAPSHOT_FORMAT_UNSUPPORTED);
            }
            return objectMapper.readValue(snapshotJson, new TypeReference<>() {});
        } catch (BadRequestException e) {
            throw e;
        } catch (JsonProcessingException e) {
            throw new BadRequestException(ErrorCode.GROUP_TREE_PARSE_FAILED, e);
        }
    }

    public boolean isCurrentSnapshotFormat(String snapshotJson) {
        try {
            JsonNode root = objectMapper.readTree(snapshotJson);
            return root != null
                    && root.isObject()
                    && isSupportedSnapshotVersion(root.path("snapshotVersion").asInt());
        } catch (JsonProcessingException e) {
            return false;
        }
    }

    public void restore(String snapshotJson, Long userId, ClassificationMarket market, Long snapshotId) {
        MineSnapshotPayload snapshot = parseSnapshot(snapshotJson);
        validateSnapshot(snapshot, market);

        mineStockGroupRepository.deleteAllOfUserInMarket(userId, market);
        mineGroupRepository.deleteAll(mineGroupRepository.findAllByUserIdAndMarket(userId, market));
        if (market.keepsSettingsInSnapshot()) {
            mineStockAliasRepository.deleteAll(mineStockAliasRepository.findAllByIdUserId(userId));
            colorScaleThresholdRepository.deleteAllByUserId(userId);
            marketValueTierThresholdRepository.deleteAllByUserId(userId);
        }
        // IDENTITY 전략은 save() 즉시 INSERT하는데 위 delete들은 flush 전까지 큐에만 쌓여있어,
        // flush 없이 restoreGroups를 부르면 같은 (user_id, name) 등 유니크 제약을 건드려 충돌한다.
        mineGroupRepository.flush();

        Map<Long, MineGroup> groupBySnapshotId = restoreGroups(snapshot.groups(), userId, market, snapshotId);
        // 옛 스냅샷에는 보호 업종이 없을 수 있어서, 복원한 트리에 없는 보호 업종을 채운다.
        protectedGroupService.ensureForUser(userId, market);
        List<MineStockGroup> assignments = snapshot.assignments().stream()
                .map(assignment -> MineStockGroup.create(
                        userId,
                        market,
                        assignment.stockCode(),
                        groupBySnapshotId.get(assignment.groupId()).getId()))
                .toList();
        mineStockGroupRepository.saveAll(assignments);
        if (market.keepsSettingsInSnapshot()) {
            restoreSettings(snapshot, userId);
        }
        // 복원한 배정 중 지금 거래 정지인 종목은 거래 정지 업종으로 맞춘다(MARKETRY 발행 사용자는 고정본이라 제외된다).
        if (market.locksSuspendedStocks()) {
            suspendedStockClassificationService.applyCurrentExclusionsToUser(userId);
        }
    }

    /** 화면 설정은 되돌리지 않는다. 설정은 네 나라와 모든 모드가 함께 쓰므로 한국 분류를 되돌려도 지금 값을 남긴다. */
    private void restoreSettings(MineSnapshotPayload snapshot, Long userId) {
        mineStockAliasRepository.saveAll(snapshot.aliases().stream()
                .map(alias -> MineStockAlias.create(userId, alias.stockCode(), alias.alias()))
                .toList());
        colorScaleThresholdRepository.saveAll(snapshot.scaleThresholds().stream()
                .map(threshold -> ColorScaleThreshold.create(
                        userId, threshold.thresholdPercent(), threshold.color(), threshold.colorLabel()))
                .toList());
        marketValueTierThresholdRepository.saveAll(snapshot.valueTierThresholds().stream()
                .map(threshold -> MarketValueTierThreshold.create(
                        userId, threshold.label(), threshold.thresholdValue(), threshold.excludedByDefault()))
                .toList());
    }

    private Map<Long, MineGroup> restoreGroups(
            List<MineSnapshotPayload.Group> groups, Long userId, ClassificationMarket market, Long snapshotId) {
        Map<Long, MineGroup> restored = new HashMap<>();
        Set<Long> pending = groups.stream().map(MineSnapshotPayload.Group::id).collect(Collectors.toSet());
        while (!pending.isEmpty()) {
            List<MineSnapshotPayload.Group> ready = groups.stream()
                    .filter(group -> pending.contains(group.id()))
                    .filter(group -> group.parentId() == null || restored.containsKey(group.parentId()))
                    .toList();
            if (ready.isEmpty()) {
                throw new BadRequestException(ErrorCode.GROUP_TREE_PARSE_FAILED);
            }
            for (MineSnapshotPayload.Group group : ready) {
                UUID stableKey = group.stableKey() == null ? UUID.randomUUID() : group.stableKey();
                MineGroup entity = group.parentId() == null
                        ? MineGroup.createParent(userId, market, group.name(), stableKey)
                        : MineGroup.createChild(userId, group.name(), restored.get(group.parentId()), stableKey);
                if (group.excluded()) {
                    entity.exclude();
                }
                entity.tagSnapshot(snapshotId);
                restored.put(group.id(), mineGroupRepository.save(entity));
                pending.remove(group.id());
            }
        }
        return restored;
    }

    private static boolean isSupportedSnapshotVersion(int version) {
        return version == SNAPSHOT_VERSION || version == LEGACY_SNAPSHOT_VERSION;
    }

    private void validateSnapshot(MineSnapshotPayload snapshot, ClassificationMarket market) {
        Set<Long> groupIds =
                snapshot.groups().stream().map(MineSnapshotPayload.Group::id).collect(Collectors.toSet());
        boolean hasInvalidParent = snapshot.groups().stream()
                .anyMatch(group -> group.parentId() != null && !groupIds.contains(group.parentId()));
        boolean hasInvalidAssignment =
                snapshot.assignments().stream().anyMatch(assignment -> !groupIds.contains(assignment.groupId()));
        Set<String> stockCodes = snapshot.assignments().stream()
                .map(MineSnapshotPayload.StockAssignment::stockCode)
                .collect(Collectors.toSet());
        if (market.keepsSettingsInSnapshot()) {
            stockCodes.addAll(snapshot.aliases().stream()
                    .map(MineSnapshotPayload.StockAlias::stockCode)
                    .toList());
        }
        if (hasInvalidParent || hasInvalidAssignment || !classifiableStocks.existsAll(market, stockCodes)) {
            throw new BadRequestException(ErrorCode.GROUP_TREE_PARSE_FAILED);
        }
    }

    private Map<String, Object> parsePreferences(String json) {
        try {
            if (json == null || json.isBlank()) {
                return Map.of();
            }
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new BadRequestException(ErrorCode.GROUP_TREE_PARSE_FAILED, e);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new BadRequestException(ErrorCode.GROUP_TREE_SERIALIZE_FAILED, e);
        }
    }
}
