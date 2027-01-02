package kr.co.marketry.domain.stock.collector;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.co.marketry.domain.stock.client.LaborStatisticsClient;
import kr.co.marketry.domain.stock.dto.LaborStatisticsResponse;
import kr.co.marketry.domain.stock.dto.LaborStatisticsResponse.Observation;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * CPI·PPI·고용보고서의 숫자. 기준 파일(indicator-values.csv)에서 시작해 새로 받은 값으로 덮는다. 받은 값은 메모리에만 있어 서버가 켜진 직후나
 * 출처가 막혔을 때는 파일의 값을 쓴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IndicatorValueCollector {
    private static final Map<MarketEventKind, String> SERIES_IDS = Map.of(
            MarketEventKind.CPI, "CUUR0000SA0", // 전체 소비자물가 지수, 계절 조정 전
            MarketEventKind.PPI, "WPUFD4", // 최종 수요 생산자물가 지수, 계절 조정 전
            MarketEventKind.JOBS, "CES0000000001"); // 비농업 일자리 수(천 명), 계절 조정
    private static final String NO_DATA_MARKER = "-";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final LaborStatisticsClient client;
    private volatile Map<String, Map<YearMonth, BigDecimal>> levels = readFile();

    /** 전년 대비를 계산하려고 지난해부터 받는다. */
    public void collect(int year) {
        Map<String, Map<YearMonth, BigDecimal>> updated = new HashMap<>();
        levels.forEach((seriesId, values) -> updated.put(seriesId, new HashMap<>(values)));
        for (LaborStatisticsResponse.Series series : client.fetch(List.copyOf(SERIES_IDS.values()), year - 1, year)) {
            Map<YearMonth, BigDecimal> values = updated.get(series.seriesId());
            for (Observation observation : series.data()) {
                if (NO_DATA_MARKER.equals(observation.value()) == false) {
                    values.put(monthOf(observation), new BigDecimal(observation.value()));
                }
            }
        }
        levels = updated;
        log.info("[지표 숫자 수집 완료] | context : {}", year);
    }

    /** 발표일의 바로 앞 달 숫자가 이번 발표이고, 그 앞 달이 전월이다. */
    public MarketEvent addValues(MarketEvent event) {
        if (SERIES_IDS.containsKey(event.kind()) == false) {
            return event;
        }
        YearMonth month = YearMonth.from(event.date()).minusMonths(1);
        return event.withValue(findValue(event.kind(), month))
                .withPreviousValue(findValue(event.kind(), month.minusMonths(1)));
    }

    private BigDecimal findValue(MarketEventKind kind, YearMonth month) {
        Map<YearMonth, BigDecimal> values = levels.get(SERIES_IDS.get(kind));
        BigDecimal level = values.get(month);
        BigDecimal base = values.get(kind == MarketEventKind.JOBS ? month.minusMonths(1) : month.minusYears(1));
        if (level == null || base == null) {
            return null;
        }
        if (kind == MarketEventKind.JOBS) {
            return level.subtract(base);
        }
        return level.subtract(base).multiply(HUNDRED).divide(base, 1, RoundingMode.HALF_UP);
    }

    private static YearMonth monthOf(Observation observation) {
        return YearMonth.of(
                Integer.parseInt(observation.year()),
                Integer.parseInt(observation.period().substring(1)));
    }

    private static Map<String, Map<YearMonth, BigDecimal>> readFile() {
        Map<String, Map<YearMonth, BigDecimal>> result = new HashMap<>();
        for (String line : ResourceLines.read("indicator-values.csv")) {
            String[] fields = line.split(",", -1);
            result.computeIfAbsent(fields[0], key -> new HashMap<>())
                    .put(YearMonth.parse(fields[1]), new BigDecimal(fields[2]));
        }
        return result;
    }
}
