package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;

import kr.co.marketry.domain.stock.client.EventCalendarClient;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/**
 * 출처 네 곳에 실제로 접속해 파일(economic-events.csv)과 비교한다. 페이지 모양이 바뀌었는지, 파일에 더할 날짜가 있는지 볼 때 실행한다.
 *
 * <p>실행: {@code ./gradlew manualTest --tests '*EventCalendarManualTest'}
 */
@Tag("manual")
class EventCalendarManualTest {

    @Test
    void 출처에서_받은_일정이_파일과_같다() {
        EventCalendarClient client = new EventCalendarClient(RestClient.create());
        for (var kind : MarketEventCollector.COLLECTED_KINDS) {
            var fetched = EventCalendarParser.parse(kind, client.fetch(kind));
            assertThat(EconomicEvents.merge(EconomicEvents.find(kind), fetched).stream()
                            .filter(event -> event.date().getYear() >= 2026)
                            .toList())
                    .as(kind.getCode())
                    .containsExactlyInAnyOrderElementsOf(EconomicEvents.find(kind))
                    .noneMatch(MarketEvent::cancelled);
        }
    }
}
