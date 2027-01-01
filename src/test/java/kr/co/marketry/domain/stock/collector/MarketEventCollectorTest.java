package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import kr.co.marketry.domain.stock.client.EventCalendarClient;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.dto.MarketEventResponse.KindStatus;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import org.junit.jupiter.api.Test;

class MarketEventCollectorTest {
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 2);

    private final EventCalendarClient client = mock(EventCalendarClient.class);
    private final MarketEventCollector collector = new MarketEventCollector(client);

    @Test
    void 출처를_못_받아도_파일에_적힌_일정을_준다() {
        when(client.fetch(any())).thenThrow(new IllegalStateException("막힘"));

        assertThat(collector.collect(MarketEventCollector.COLLECTED_KINDS))
                .isEqualTo(MarketEventCollector.COLLECTED_KINDS);

        List<MarketEvent> events = collector.findEvents(TODAY);
        assertThat(events)
                .extracting(MarketEvent::id)
                .contains("fed:2027-01-27", "ecb:2028-12-07", "fred:10:2027-01-13");
        assertThat(collector.findStatuses(events))
                .allMatch(KindStatus::available)
                .extracting(KindStatus::lastSuccessAt)
                .allMatch(Objects::isNull);
    }

    @Test
    void 받은_종류만_마지막_성공_시각이_생긴다() {
        StringBuilder html = new StringBuilder("<h2 id=\"p2027\">2027</h2><table>");
        for (String date : List.of(
                "Jan. 21 (Thurs.), 22",
                "Mar. 17 (Wed.), 18",
                "Apr. 27 (Tues.), 28",
                "June 10 (Thurs.), 11",
                "July 21 (Wed.), 22",
                "Sept. 21 (Tues.), 22",
                "Oct. 28 (Thurs.), 29",
                "Dec. 15 (Wed.), 16")) {
            html.append("<tr><td>").append(date).append(" (Fri.)</td></tr>");
        }
        when(client.fetch(MarketEventKind.BOJ)).thenReturn(html + "</table>");

        assertThat(collector.collect(List.of(MarketEventKind.BOJ))).isEmpty();

        List<MarketEvent> events = collector.findEvents(TODAY);
        assertThat(events)
                .filteredOn(event -> event.id().equals("boj:2027-12-16"))
                .singleElement()
                .satisfies(event -> assertThat(event.previousIds()).containsExactly("boj:2027-12-17"));
        assertThat(collector.findStatuses(events))
                .filteredOn(status -> status.lastSuccessAt() != null)
                .extracting(KindStatus::kind)
                .containsExactly(MarketEventKind.BOJ);
    }
}
