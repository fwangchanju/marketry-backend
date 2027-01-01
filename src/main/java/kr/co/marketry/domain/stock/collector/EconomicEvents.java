package kr.co.marketry.domain.stock.collector;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;

/**
 * 금리 결정과 미국 지표의 발표일(economic-events.csv). 금통위·CPI·PPI·고용보고서는 이 파일이 원본이라 해마다 직접 더한다.
 *
 * <p>FOMC·ECB·BOJ·PCE는 서버가 출처에서 다시 받고, 파일은 비교할 기준이 된다. 서버가 다시 켜져도 기준이 같아 날짜가 바뀐 일정의 옛 id를 다시
 * 찾아낼 수 있다.
 */
final class EconomicEvents {
    private static final Map<MarketEventKind, List<MarketEvent>> EVENTS =
            ResourceLines.read("economic-events.csv").stream()
                    .map(EconomicEvents::parse)
                    .collect(Collectors.groupingBy(MarketEvent::kind));
    // 이보다 멀면 옮긴 회의가 아니라 다른 회의로 본다. 회의 간격은 짧아도 다섯 주다.
    private static final int MAX_MOVED_DAYS = 30;

    private EconomicEvents() {}

    static List<MarketEvent> find(MarketEventKind kind) {
        return EVENTS.get(kind);
    }

    /**
     * 새로 받은 일정을 기준에 맞춘다. 받은 범위 안인데 사라진 일정은 가까운 새 일정으로 옮긴 것으로 보아 옛 id를 잇고, 없으면 취소로 남긴다. 지나간
     * 회의를 지우는 출처가 있어 받은 첫 일정보다 앞선 것은 기준대로 둔다.
     */
    static List<MarketEvent> merge(List<MarketEvent> base, List<MarketEvent> fetched) {
        Map<String, MarketEvent> result = fetched.stream()
                .collect(Collectors.toMap(MarketEvent::id, Function.identity(), EconomicEvents::latest));
        if (result.isEmpty()) {
            throw new BadRequestException(ErrorCode.MARKET_EVENT_COLLECT_FAILED, "일정 없음");
        }
        LocalDate first = result.values().stream()
                .map(MarketEvent::date)
                .min(Comparator.naturalOrder())
                .orElseThrow();
        int lastYear = result.values().stream()
                .mapToInt(event -> event.date().getYear())
                .max()
                .orElseThrow();
        List<MarketEvent> covered = base.stream()
                .filter(event ->
                        event.date().isBefore(first) == false && event.date().getYear() <= lastYear)
                .toList();
        List<MarketEvent> missing = covered.stream()
                .filter(event -> result.containsKey(event.id()) == false)
                .toList();
        // 한꺼번에 많이 사라지면 취소가 아니라 페이지 모양이 바뀐 것이다.
        if (missing.size() * 2 > covered.size()) {
            throw new BadRequestException(ErrorCode.MARKET_EVENT_COLLECT_FAILED, "사라진 일정", missing.size());
        }
        List<MarketEvent> added = new ArrayList<>(result.values().stream()
                .filter(event -> base.stream().noneMatch(known -> known.id().equals(event.id())))
                .toList());
        for (MarketEvent event : missing) {
            Optional<MarketEvent> moved = added.stream()
                    .filter(candidate -> daysBetween(event, candidate) <= MAX_MOVED_DAYS)
                    .min(Comparator.comparingLong(candidate -> daysBetween(event, candidate)));
            if (moved.isPresent()) {
                added.remove(moved.get());
                result.put(moved.get().id(), moved.get().replacing(event.id()));
            } else {
                result.put(event.id(), event.cancel());
            }
        }
        base.stream().filter(event -> covered.contains(event) == false).forEach(event -> result.put(event.id(), event));
        return List.copyOf(result.values());
    }

    private static MarketEvent latest(MarketEvent left, MarketEvent right) {
        if (left.sequence() != null && left.sequence() > right.sequence()) {
            return left;
        }
        return right;
    }

    private static long daysBetween(MarketEvent left, MarketEvent right) {
        return Math.abs(ChronoUnit.DAYS.between(left.date(), right.date()));
    }

    // PCE는 BEA 달력의 UID와 시각을 그대로 적는다.
    private static MarketEvent parse(String line) {
        String[] fields = line.split(",", -1);
        MarketEventKind kind = MarketEventKind.codeOf(fields[0]);
        if (kind == MarketEventKind.PCE) {
            return MarketEvent.release(
                    kind, kind.getIdPrefix() + fields[2], OffsetDateTime.parse(fields[1]), Integer.valueOf(fields[3]));
        }
        return MarketEvent.release(kind, LocalDate.parse(fields[1]));
    }
}
