package kr.co.marketry.domain.stock.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 하루 동안 저장한 종목별 등락률. GRAPH의 선은 시각마다 지도를 통째로 받지 않고 이 응답 하나로 그린다.
 * changeRates의 각 목록은 times와 순서·길이가 같고, 그 시각에 저장된 값이 없으면 null이다(앞뒤 값으로 채우지 않는다).
 */
public record DayFlow(List<LocalDateTime> times, Map<String, BigDecimal[]> changeRates) {
    private static final int CHANGE_RATE_SCALE = 2;

    public static DayFlow from(List<Point> points) {
        List<LocalDateTime> times =
                points.stream().map(Point::snapshotTime).distinct().sorted().toList();
        Map<LocalDateTime, Integer> indexByTime = new HashMap<>();
        for (LocalDateTime time : times) {
            indexByTime.put(time, indexByTime.size());
        }
        Map<String, BigDecimal[]> changeRates = new HashMap<>();
        for (Point point : points) {
            if (point.changeRate() == null) {
                continue;
            }
            changeRates
                            .computeIfAbsent(point.stockCode(), ignored -> new BigDecimal[times.size()])[
                            indexByTime.get(point.snapshotTime())] =
                    point.changeRate().setScale(CHANGE_RATE_SCALE, RoundingMode.HALF_UP);
        }
        return new DayFlow(times, changeRates);
    }

    /** 요청한 마지막 시각까지 저장돼 더 바뀌지 않는 응답인지. 아직 쌓이는 중이거나 비어 있으면 서버 앞이 보관하지 않게 한다. */
    public boolean isCompleteUntil(LocalDateTime to) {
        return !times.isEmpty() && times.getLast().equals(to);
    }

    public record Point(String stockCode, LocalDateTime snapshotTime, BigDecimal changeRate) {}
}
