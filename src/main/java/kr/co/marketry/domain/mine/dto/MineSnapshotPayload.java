package kr.co.marketry.domain.mine.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.marketry.domain.setting.enums.ColorLabel;

public record MineSnapshotPayload(
        int snapshotVersion,
        @JsonProperty("sectors") List<Group> groups,
        List<StockAssignment> assignments,
        List<StockAlias> aliases,
        List<ScaleThreshold> scaleThresholds,
        List<ValueTierThreshold> valueTierThresholds,
        Map<String, Object> preferences) {

    public record Group(Long id, Long parentId, String name, int depth, boolean excluded, UUID stableKey) {}

    public record StockAssignment(
            String stockCode, @JsonProperty("sectorId") Long groupId) {}

    public record StockAlias(String stockCode, String alias) {}

    public record ScaleThreshold(BigDecimal thresholdPercent, String color, ColorLabel colorLabel) {}

    public record ValueTierThreshold(String label, Long thresholdValue, boolean excludedByDefault) {}
}
