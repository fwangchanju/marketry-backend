package kr.co.marketry.domain.stock.collector;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.stock.client.EventCalendarClient;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.dto.MarketEventResponse.KindStatus;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 일정을 한 곳에서 모은다. FOMC·ECB·BOJ·PCE는 출처에서 받아 메모리에 두고, 나머지는 파일과 계산으로 만든다. 받지 못하면 마지막으로 받은 것을, 아직 한
 * 번도 못 받았으면 파일에 적힌 것을 준다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketEventCollector {
    public static final List<MarketEventKind> COLLECTED_KINDS =
            List.of(MarketEventKind.FOMC, MarketEventKind.ECB, MarketEventKind.BOJ, MarketEventKind.PCE);
    private static final List<MarketEventKind> FILE_KINDS =
            List.of(MarketEventKind.BOK, MarketEventKind.CPI, MarketEventKind.PPI, MarketEventKind.JOBS);
    // 숫자가 나오는 발표. 한국 장이 아직 반영하지 못했으면 다음 거래일까지 HOME에 남긴다(2027-01-02 사용자 결정).
    private static final Set<MarketEventKind> RELEASE_KINDS = EnumSet.of(
            MarketEventKind.FOMC,
            MarketEventKind.ECB,
            MarketEventKind.BOJ,
            MarketEventKind.BOK,
            MarketEventKind.CPI,
            MarketEventKind.PPI,
            MarketEventKind.JOBS,
            MarketEventKind.PCE,
            MarketEventKind.EXPORT);
    private static final int FIRST_YEAR = 2026;

    private final EventCalendarClient client;
    private final IndicatorValueCollector indicatorValueCollector;
    private final PolicyRateCollector policyRateCollector;
    private final Map<MarketEventKind, Collected> collected = new ConcurrentHashMap<>();

    /** 하나가 실패해도 나머지는 받는다. 받지 못한 종류를 돌려준다. */
    public List<MarketEventKind> collect(List<MarketEventKind> kinds) {
        List<MarketEventKind> failed = new ArrayList<>();
        for (MarketEventKind kind : kinds) {
            try {
                List<MarketEvent> events = EconomicEvents.merge(
                        EconomicEvents.find(kind), EventCalendarParser.parse(kind, client.fetch(kind)));
                collected.put(kind, new Collected(events, OffsetDateTime.now(Zone.KST.zoneId())));
                log.info("[일정 수집 완료] | context : {}|{}", kind, events.size());
            } catch (RuntimeException e) {
                log.warn("[일정 수집 실패, 마지막 자료 사용] | context : {}", kind, e);
                failed.add(kind);
            }
        }
        return failed;
    }

    /** 2026년부터 내년 말까지 아는 일정 전부. 한국 날짜 순서다. */
    public List<MarketEvent> findEvents(LocalDate today) {
        int lastYear = today.getYear() + 1;
        return Stream.of(
                        COLLECTED_KINDS.stream().flatMap(kind -> findCollected(kind).stream()),
                        FILE_KINDS.stream().flatMap(kind -> EconomicEvents.find(kind).stream()),
                        MarketEventCalculator.calculate(FIRST_YEAR, lastYear).stream())
                .flatMap(events -> events)
                .filter(event ->
                        event.date().getYear() >= FIRST_YEAR && event.date().getYear() <= lastYear)
                .map(indicatorValueCollector::addValues)
                .map(policyRateCollector::addValues)
                .map(MarketEventCollector::addShownUntil)
                .sorted(Comparator.comparing(MarketEvent::koreaDate))
                .toList();
    }

    /** 그날 발표되는 미국 지표 가운데 아직 숫자를 받지 못한 것이 있는가. */
    public boolean hasMissingValue(LocalDate date) {
        return FILE_KINDS.stream()
                .flatMap(kind -> EconomicEvents.find(kind).stream())
                .filter(event ->
                        event.kind() != MarketEventKind.BOK && event.date().equals(date))
                .map(indicatorValueCollector::addValues)
                .anyMatch(event -> event.value() == null);
    }

    /** 국가마다 가장 최근에 나온 금리 결정 가운데 아직 금리를 받지 못한 것. */
    public List<MarketEvent> findDecisionsWithoutRate(OffsetDateTime now) {
        return PolicyRateCollector.KINDS.stream()
                .flatMap(kind -> findCollected(kind).stream()
                        .filter(event ->
                                event.cancelled() == false && event.koreaTime().isAfter(now) == false)
                        .max(Comparator.comparing(MarketEvent::date))
                        .stream())
                .map(policyRateCollector::addValues)
                .filter(event -> event.value() == null)
                .toList();
    }

    private static MarketEvent addShownUntil(MarketEvent event) {
        if (RELEASE_KINDS.contains(event.kind()) == false) {
            return event;
        }
        return event.withShownUntil(MarketHolidays.koreaSessionDate(event.koreaDate(), event.koreaTime()));
    }

    public List<KindStatus> findStatuses(List<MarketEvent> events) {
        return Stream.of(MarketEventKind.values())
                .map(kind -> {
                    Collected latest = collected.get(kind);
                    return new KindStatus(
                            kind,
                            events.stream().anyMatch(event -> event.kind() == kind),
                            latest == null ? null : latest.time());
                })
                .toList();
    }

    private List<MarketEvent> findCollected(MarketEventKind kind) {
        Collected latest = collected.get(kind);
        return latest == null ? EconomicEvents.find(kind) : latest.events();
    }

    private record Collected(List<MarketEvent> events, OffsetDateTime time) {}
}
