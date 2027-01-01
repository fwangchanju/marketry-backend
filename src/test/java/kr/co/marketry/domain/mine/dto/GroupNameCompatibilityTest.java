package kr.co.marketry.domain.mine.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import kr.co.marketry.domain.mine.enums.GroupDeleteBlockReason;
import kr.co.marketry.domain.view.dto.HeatmapGroupNode;
import org.junit.jupiter.api.Test;

/** sector를 group으로 바꾼 뒤에도 옛 화면의 요청·응답과 저장된 분류 사본이 그대로 통하는지 확인한다. */
class GroupNameCompatibilityTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void 응답은_새_이름과_옛_이름을_함께_보낸다() {
        JsonNode node = objectMapper.valueToTree(HeatmapGroupNode.leaf(7L, "반도체", BigDecimal.TEN, List.of()));
        assertThat(node.get("groupId").asLong()).isEqualTo(7);
        assertThat(node.get("sectorId").asLong()).isEqualTo(7);
        assertThat(node.get("groupName").asText()).isEqualTo("반도체");
        assertThat(node.get("sectorName").asText()).isEqualTo("반도체");

        JsonNode preview = objectMapper.valueToTree(
                GroupDeletePreview.blocked("반도체", GroupDeleteBlockReason.HAS_SUB_GROUPS, List.of("메모리")));
        assertThat(preview.get("blockReason").asText()).isEqualTo("HAS_SUB_SECTORS");
        assertThat(preview.get("subGroupNames")).isEqualTo(preview.get("subSectorNames"));
    }

    @Test
    void 요청은_새_이름과_옛_이름을_모두_받는다() throws Exception {
        assertThat(objectMapper
                        .readValue("{\"groupId\":3}", GroupIdRequest.class)
                        .groupId())
                .isEqualTo(3);
        assertThat(objectMapper
                        .readValue("{\"sectorId\":3}", GroupIdRequest.class)
                        .groupId())
                .isEqualTo(3);
        assertThat(objectMapper
                        .readValue("{\"stockCodes\":[\"005930\"],\"sectorId\":3}", BulkAssignRequest.class)
                        .groupId())
                .isEqualTo(3);
    }

    @Test
    void 분류_사본은_저장된_옛_이름을_그대로_쓴다() throws Exception {
        var payload = new MineSnapshotPayload(
                2,
                List.of(new MineSnapshotPayload.Group(1L, null, "반도체", 0, false, UUID.randomUUID())),
                List.of(new MineSnapshotPayload.StockAssignment("005930", 1L)),
                List.of(),
                List.of(),
                List.of(),
                null);
        String json = objectMapper.writeValueAsString(payload);
        assertThat(objectMapper.readTree(json).get("sectors")).hasSize(1);
        assertThat(objectMapper.readTree(json).at("/assignments/0/sectorId").asLong())
                .isEqualTo(1);
        assertThat(json).doesNotContain("groups").doesNotContain("groupId");
        assertThat(objectMapper.readValue(json, MineSnapshotPayload.class)).isEqualTo(payload);
    }
}
