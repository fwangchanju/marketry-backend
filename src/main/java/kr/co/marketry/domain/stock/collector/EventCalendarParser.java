package kr.co.marketry.domain.stock.collector;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;

/** 출처 페이지에서 결정·발표 날짜를 읽는다. 이틀 회의는 결과가 나오는 마지막 날이다. */
final class EventCalendarParser {
    private static final Pattern FED_HEADING = Pattern.compile("(20\\d\\d)\\s+FOMC\\s+Meetings");
    // 달을 걸친 회의는 Apr/May 30-1처럼 적힌다. 회의 없이 표결만 한 날은 날짜가 하나라 걸리지 않는다.
    private static final Pattern FED_MEETING = Pattern.compile(
            "fomc-meeting__month[^>]*>\\s*<strong>(?:[A-Za-z]+/)?([A-Za-z]+)</strong>\\s*</div>\\s*"
                    + "<div\\s+class=\"[^\"]*fomc-meeting__date[^\"]*\"[^>]*>\\s*\\d{1,2}\\s*[-–]\\s*(\\d{1,2})\\*?\\s*</div>");
    private static final Pattern ECB_ROW =
            Pattern.compile("<dt\\b[^>]*>(.*?)</dt>\\s*<dd\\b[^>]*>(.*?)</dd>", Pattern.DOTALL);
    private static final Pattern ECB_DATE = Pattern.compile("(\\d{2})/(\\d{2})/(\\d{4})");
    private static final Pattern BOJ_TABLE =
            Pattern.compile("<h2\\s+id=\"p(20\\d\\d)\"[^>]*>.*?</h2>(.*?</table>)", Pattern.DOTALL);
    private static final Pattern BOJ_ROW = Pattern.compile("<tr[^>]*>\\s*<td[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern BOJ_MEETING = Pattern.compile(
            "([A-Z][a-z]{2,8})\\.?\\s+\\d{1,2}\\s*\\([^)]*\\)\\s*,\\s*(?:([A-Z][a-z]{2,8})\\.?\\s+)?(\\d{1,2})\\s*\\(");
    private static final DateTimeFormatter UTC_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");

    private EventCalendarParser() {}

    static List<MarketEvent> parse(MarketEventKind kind, String text) {
        return switch (kind) {
            case FOMC -> parseFed(text);
            case ECB -> parseEcb(text);
            case BOJ -> parseBoj(text);
            case PCE -> parseBea(text);
            default -> throw new IllegalArgumentException(kind.getCode());
        };
    }

    private static List<MarketEvent> parseFed(String html) {
        List<MarketEvent> events = new ArrayList<>();
        int year = 0;
        int start = 0;
        Matcher heading = FED_HEADING.matcher(html);
        while (heading.find()) {
            addFedMeetings(events, year, html.substring(start, heading.start()));
            year = Integer.parseInt(heading.group(1));
            start = heading.end();
        }
        addFedMeetings(events, year, html.substring(start));
        return events;
    }

    private static void addFedMeetings(List<MarketEvent> events, int year, String block) {
        Matcher meeting = FED_MEETING.matcher(block);
        while (year > 0 && meeting.find()) {
            events.add(release(MarketEventKind.FOMC, year, meeting.group(1), meeting.group(2)));
        }
    }

    private static List<MarketEvent> parseEcb(String html) {
        List<MarketEvent> events = new ArrayList<>();
        Matcher row = ECB_ROW.matcher(html);
        while (row.find()) {
            String meeting = toText(row.group(2));
            Matcher date = ECB_DATE.matcher(row.group(1));
            // 둘째 날 표시가 빠진 해외 회의도 있어 기자회견이 있는 날을 결정일로 본다.
            boolean isDecision =
                    meeting.contains("monetary policy meeting") && meeting.contains("followed by press conference");
            if (isDecision && date.find()) {
                events.add(MarketEvent.release(
                        MarketEventKind.ECB,
                        LocalDate.of(
                                Integer.parseInt(date.group(3)),
                                Integer.parseInt(date.group(2)),
                                Integer.parseInt(date.group(1)))));
            }
        }
        return events;
    }

    private static List<MarketEvent> parseBoj(String html) {
        List<MarketEvent> events = new ArrayList<>();
        Matcher table = BOJ_TABLE.matcher(html);
        while (table.find()) {
            Matcher row = BOJ_ROW.matcher(table.group(2));
            while (row.find()) {
                Matcher meeting = BOJ_MEETING.matcher(toText(row.group(1)));
                if (meeting.find()) {
                    String month = meeting.group(2) == null ? meeting.group(1) : meeting.group(2);
                    events.add(release(MarketEventKind.BOJ, Integer.parseInt(table.group(1)), month, meeting.group(3)));
                }
            }
        }
        return events;
    }

    // 달력 파일은 긴 줄을 나누고 다음 줄을 빈칸으로 시작한다.
    private static List<MarketEvent> parseBea(String calendar) {
        List<MarketEvent> events = new ArrayList<>();
        String[] blocks = calendar.replaceAll("\\r?\\n[ \\t]", "").split("BEGIN:VEVENT", -1);
        for (int index = 1; index < blocks.length; index++) {
            Map<String, String> fields = new HashMap<>();
            blocks[index].lines().filter(line -> line.contains(":")).forEach(line -> {
                String[] parts = line.split(":", 2);
                fields.putIfAbsent(parts[0].split(";", 2)[0], parts[1].strip());
            });
            if (fields.getOrDefault("SUMMARY", "").startsWith("Personal Income and Outlays")) {
                events.add(toPce(fields));
            }
        }
        return events;
    }

    private static MarketEvent toPce(Map<String, String> fields) {
        MarketEvent event = MarketEvent.release(
                MarketEventKind.PCE,
                MarketEventKind.PCE.getIdPrefix() + fields.get("UID"),
                LocalDateTime.parse(fields.get("DTSTART"), UTC_TIME).atOffset(ZoneOffset.UTC),
                Integer.valueOf(fields.getOrDefault("SEQUENCE", "0")));
        return "CANCELLED".equals(fields.get("STATUS")) ? event.cancel() : event;
    }

    private static MarketEvent release(MarketEventKind kind, int year, String month, String day) {
        return MarketEvent.release(kind, LocalDate.of(year, monthOf(month), Integer.parseInt(day)));
    }

    private static Month monthOf(String name) {
        for (Month month : Month.values()) {
            if (month.name().startsWith(name.substring(0, 3).toUpperCase(Locale.ROOT))) {
                return month;
            }
        }
        throw new IllegalArgumentException(name);
    }

    private static String toText(String html) {
        return html.replaceAll("<[^>]+>", " ").replace("&nbsp;", " ").replaceAll("\\s+", " ");
    }
}
