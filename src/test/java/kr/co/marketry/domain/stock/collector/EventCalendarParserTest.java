package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import org.junit.jupiter.api.Test;

class EventCalendarParserTest {

    @Test
    void FOMC는_둘째_날_14시를_한국_시각으로_바꾸고_표결만_한_날은_뺀다() {
        String html = """
                <h4>2027 FOMC Meetings</h4>%s%s%s<h4>2026 FOMC Meetings</h4>%s
                """.formatted(
                        fed("January", "26-27"),
                        fed("Apr/May", "30-1*"),
                        fed("August", "22 (notation vote)"),
                        fed("June", "16-17*"));

        assertThat(summary(EventCalendarParser.parse(MarketEventKind.FOMC, html)))
                .containsExactly(
                        "fed:2027-01-27 2027-01-28T04:00+09:00",
                        "fed:2027-05-01 2027-05-02T03:00+09:00",
                        "fed:2026-06-17 2026-06-18T03:00+09:00");
    }

    @Test
    void ECB는_기자회견이_있는_통화정책회의만_읽는다() {
        String html = """
                <dt>17/03/2027</dt><dd>Governing Council of the ECB: monetary policy meeting in Frankfurt (Day 1)</dd>
                <dt>18/03/2027</dt>
                <dd>Governing Council of the ECB: monetary policy meeting in Frankfurt (Day 2), followed by press conference</dd>
                <dt>24/03/2027</dt><dd>Governing Council of the ECB: non-monetary policy meeting in Frankfurt</dd>
                <dt>28/10/2027</dt><dd>Governing Council of the ECB: monetary policy meeting hosted by the Bulgarian National Bank, followed by press conference</dd>
                """;

        assertThat(summary(EventCalendarParser.parse(MarketEventKind.ECB, html)))
                .containsExactly("ecb:2027-03-18 2027-03-18T22:15+09:00", "ecb:2027-10-28 2027-10-28T21:15+09:00");
    }

    @Test
    void BOJ는_회의_마지막_날을_읽는다() {
        String html = """
                <h2 id="p2027">2027</h2><table><tr><th>Date</th></tr>
                <tr><td>Jan. 21 (Thurs.), 22 (Fri.)</td><td>Jan. 30</td></tr>
                <tr><td>June 30 (Wed.), July 1 (Thurs.)</td><td></td></tr></table>
                """;

        assertThat(summary(EventCalendarParser.parse(MarketEventKind.BOJ, html)))
                .containsExactly("boj:2027-01-22 2027-01-22T11:45+09:00", "boj:2027-07-01 2027-07-01T11:45+09:00");
    }

    @Test
    void PCE는_나뉜_줄을_잇고_UID와_수정_번호를_읽으며_다른_발표는_뺀다() {
        String calendar = String.join(
                "\r\n",
                "BEGIN:VCALENDAR",
                "BEGIN:VEVENT",
                "SUMMARY:Gross Domestic Product",
                "DTSTART:20270128T133000Z",
                "UID:gdp",
                "END:VEVENT",
                "BEGIN:VEVENT",
                "SUMMARY:Personal Income and",
                "  Outlays\\, December 2026",
                "DTSTART;VALUE=DATE-TIME:20270128T133000Z",
                "UID:abc",
                "SEQUENCE:2",
                "END:VEVENT",
                "END:VCALENDAR");

        List<MarketEvent> events = EventCalendarParser.parse(MarketEventKind.PCE, calendar);

        assertThat(summary(events)).containsExactly("bea:abc 2027-01-28T22:30+09:00");
        assertThat(events.getFirst().sequence()).isEqualTo(2);
    }

    private static String fed(String month, String days) {
        return """
                <div class="fomc-meeting__month col-xs-5"><strong>%s</strong></div>
                <div class="fomc-meeting__date col-xs-4">%s</div>
                """.formatted(month, days);
    }

    private static List<String> summary(List<MarketEvent> events) {
        return events.stream()
                .map(event -> event.id() + " " + event.koreaTime())
                .toList();
    }
}
