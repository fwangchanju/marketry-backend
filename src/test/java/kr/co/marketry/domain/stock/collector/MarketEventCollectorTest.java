package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import kr.co.marketry.domain.stock.client.BankOfKoreaClient;
import kr.co.marketry.domain.stock.client.EventCalendarClient;
import kr.co.marketry.domain.stock.client.LaborStatisticsClient;
import kr.co.marketry.domain.stock.client.PolicyRateClient;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.dto.MarketEventResponse.KindStatus;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import org.junit.jupiter.api.Test;

class MarketEventCollectorTest {
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 2);

    private final EventCalendarClient client = mock(EventCalendarClient.class);
    private final MarketEventCollector collector = new MarketEventCollector(
            client,
            new IndicatorValueCollector(mock(LaborStatisticsClient.class)),
            new PolicyRateCollector(mock(PolicyRateClient.class), mock(BankOfKoreaClient.class)));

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

    @Test
    void 장_마감_뒤에_나온_발표는_다음_한국_거래일까지_남긴다() {
        List<MarketEvent> events = collector.findEvents(TODAY);

        // 금요일 밤 고용보고서는 월요일까지, 장중에 나온 금통위는 그날까지다.
        assertThat(shownUntil(events, "fred:50:2027-01-08")).isEqualTo("2027-01-11");
        assertThat(shownUntil(events, "bok:2027-01-14")).isEqualTo("2027-01-14");
        // 금요일 밤 고용보고서 뒤로 설 연휴가 이어져 수요일까지 남는다.
        assertThat(shownUntil(events, "fred:50:2027-02-05")).isEqualTo("2027-02-10");
        assertThat(shownUntil(events, "market:2027-01-14|한국|expiry|옵션 만기")).isNull();
    }

    @Test
    void 금리를_받을_결정은_발표_시각이_지난_가장_최근_것이다() {
        // FOMC는 한국 시각 1월 28일 04:00에 나온다.
        assertThat(collector.findDecisionsWithoutRate(OffsetDateTime.parse("2027-01-28T03:59:00+09:00")))
                .extracting(MarketEvent::id)
                .containsExactly("boj:2027-01-22", "bok:2027-01-14");
        assertThat(collector.findDecisionsWithoutRate(OffsetDateTime.parse("2027-01-28T04:01:30+09:00")))
                .extracting(MarketEvent::id)
                .containsExactly("fed:2027-01-27", "boj:2027-01-22", "bok:2027-01-14");
        assertThat(collector.findDecisionsWithoutRate(OffsetDateTime.parse("2027-01-02T09:00:00+09:00")))
                .isEmpty();
    }

    private static LocalDate shownUntil(List<MarketEvent> events, String id) {
        return events.stream()
                .filter(event -> event.id().equals(id))
                .findFirst()
                .orElseThrow()
                .shownUntil();
    }
}
