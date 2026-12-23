package kr.co.marketry.domain.notification.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import kr.co.marketry.domain.view.dto.TopSectorItem;
import org.springframework.stereotype.Component;

// 그룹 등락률 순위 텍스트 조립 — 순위 확정(필터·정렬)은 HeatmapQueryService가
// 끝낸 뒤 넘겨주므로, 여기는 줄 조립과 퍼센트 포맷만 한다. 조회 의존성은 없다.
@Component
public class SectorRankingTextBuilder {

    private static final ObjectMapper ROW_MAPPER = new ObjectMapper();
    // 텔레그램 캡션은 상위 업종을 한 줄에 하나씩 표시한다.
    private static final String CAPTION_LINE_SEPARATOR = "\n";

    /** 정기 발송 캡션 — 두 마켓을 합친 전체 기준 상위 업종을 "업종 등락률" 한 줄씩 보여준다. 헤더와 마켓 구분 줄은 안 붙인다.
     * 단위는 등락률(now) 그대로라 %다(변화율 %p가 아님). */
    public String buildMapCaption(List<TopSectorItem> topSectors) {
        return topSectors.stream()
                .map(this::formatTopSectorChangeRate)
                .collect(Collectors.joining(CAPTION_LINE_SEPARATOR));
    }

    /** 이미지에 그려진 그룹 등락률 막대의 값(렌더러가 같은 화면에서 읽은 행 JSON: {"name":"헬스케어","value":"+1.91"})으로 캡션을 만든다 —
     * 이미지와 숫자가 어긋날 수 없다. 등락률이 가장 높은 상위 count개를 "업종 등락률" 한 줄씩으로 만든다. 행이 count개보다 적거나
     * 읽을 수 없는 값이 있으면 null이라 호출부가 서버 계산 캡션으로 넘어간다. */
    public String buildCaptionFromRenderedRows(List<String> rows, int count) {
        try {
            List<RenderedRow> parsed = rows.stream().map(this::parseRow).toList();
            if (parsed.size() < count) {
                return null;
            }
            return parsed.stream()
                    .sorted(Comparator.comparing(RenderedRow::value).reversed())
                    .limit(count)
                    .map(row -> row.name() + " " + row.valueLabel() + "%")
                    .collect(Collectors.joining(CAPTION_LINE_SEPARATOR));
        } catch (Exception e) {
            return null;
        }
    }

    private RenderedRow parseRow(String json) {
        try {
            JsonNode node = ROW_MAPPER.readTree(json);
            String label = node.get("value").asText();
            return new RenderedRow(node.get("name").asText(), label, new BigDecimal(label));
        } catch (Exception e) {
            throw new IllegalArgumentException("읽을 수 없는 행: " + json, e);
        }
    }

    private record RenderedRow(String name, String valueLabel, BigDecimal value) {}

    private String formatTopSectorChangeRate(TopSectorItem top) {
        BigDecimal value = top.changeRate();
        BigDecimal rounded = value.setScale(1, RoundingMode.HALF_UP);
        String sign = value.signum() > 0 ? "+" : value.signum() < 0 && rounded.signum() == 0 ? "-" : "";
        return top.sectorName() + " " + sign + rounded.toPlainString() + "%";
    }
}
