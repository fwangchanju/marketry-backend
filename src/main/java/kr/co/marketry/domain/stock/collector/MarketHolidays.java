package kr.co.marketry.domain.stock.collector;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;

/**
 * 거래소가 공지한 휴장·조기 폐장·지연 개장(market-holidays.csv). 해마다 다음 해 공지가 나오면 파일에 더한다.
 *
 * <p>이름은 사용자의 캘린더가 메모와 별을 잇는 열쇠라 이미 있는 줄의 이름을 바꾸지 않는다.
 */
public final class MarketHolidays {
    private static final String KOREA = "한국";
    private static final LocalTime KOREA_CLOSE = LocalTime.of(15, 30);
    private static final List<Entry> ENTRIES = ResourceLines.read("market-holidays.csv").stream()
            .map(MarketHolidays::parse)
            .toList();
    private static final Map<String, Set<LocalDate>> CLOSED_DATES = ENTRIES.stream()
            .filter(entry -> entry.kind() == MarketEventKind.CLOSED)
            .collect(Collectors.groupingBy(
                    Entry::country, Collectors.mapping(Entry::date, Collectors.toUnmodifiableSet())));

    private MarketHolidays() {}

    public static List<Entry> entries() {
        return ENTRIES;
    }

    /** 주말이거나 공지된 휴장일인가. */
    public static boolean isClosed(String country, LocalDate date) {
        return date.getDayOfWeek() == DayOfWeek.SATURDAY
                || date.getDayOfWeek() == DayOfWeek.SUNDAY
                || CLOSED_DATES.get(country).contains(date);
    }

    /** 발표가 처음으로 반영되는 한국 거래일. 장 마감(15:30) 뒤나 쉬는 날에 나왔으면 다음 거래일이다. 시각이 없으면 장이 열리기 전에 나온 것으로 본다. */
    static LocalDate koreaSessionDate(LocalDate koreaDate, OffsetDateTime koreaTime) {
        LocalDate date = koreaDate;
        if (koreaTime != null && koreaTime.toLocalTime().isBefore(KOREA_CLOSE) == false) {
            date = date.plusDays(1);
        }
        while (isClosed(KOREA, date)) {
            date = date.plusDays(1);
        }
        return date;
    }

    /** 그 국가의 그해 휴장일을 알고 있는가. 모르는 해의 거래일은 계산할 수 없다. */
    public static boolean covers(String country, int year) {
        return CLOSED_DATES.get(country).stream().anyMatch(date -> date.getYear() == year);
    }

    /** 일정표에 넣을 모양으로 바꾼다. 캘린더의 열쇠에는 조기 폐장의 제목이 한국 시각으로 들어간다. */
    public static MarketEvent toEvent(Entry entry) {
        String idTitle = entry.title();
        OffsetDateTime time = openTime(entry.country(), entry.date());
        if (entry.time() != null) {
            time = entry.date()
                    .atTime(entry.time())
                    .atZone(zoneOf(entry.country()))
                    .toOffsetDateTime();
        }
        if (entry.kind() == MarketEventKind.EARLY_CLOSE) {
            idTitle = "익일 %s 폐장"
                    .formatted(time.atZoneSameInstant(Zone.KST.zoneId()).toLocalTime());
        }
        return MarketEvent.of(
                entry.kind(),
                marketId(entry.date(), entry.country(), entry.kind().getCode(), idTitle),
                entry.title(),
                null,
                entry.country(),
                entry.date(),
                time);
    }

    static String marketId(LocalDate date, String country, String type, String title) {
        return "market:%s|%s|%s|%s".formatted(date, country, type, title);
    }

    /** 평소 개장 시각. 휴장과 만기는 사용자의 캘린더처럼 그날 시장이 열리는(열렸을) 시각에 적는다(2027-01-02 사용자 결정). */
    static OffsetDateTime openTime(String country, LocalDate date) {
        LocalTime open =
                switch (country) {
                    case "한국", "일본" -> LocalTime.of(9, 0);
                    case "대만" -> LocalTime.of(10, 0);
                    case "중국" -> LocalTime.of(10, 30);
                    case "미국" -> LocalTime.of(9, 30);
                    default -> throw new IllegalArgumentException("개장 시각을 모르는 국가: " + country);
                };
        return date.atTime(open).atZone(zoneOf(country)).toOffsetDateTime();
    }

    /** 미국만 현지 시각으로 적는다. 나머지 국가는 서머타임이 없어 한국 시각으로 적는다. */
    static ZoneId zoneOf(String country) {
        return country.equals("미국") ? UsaMarketSession.NEW_YORK : Zone.KST.zoneId();
    }

    private static Entry parse(String line) {
        String[] fields = line.split(",", -1);
        return new Entry(
                LocalDate.parse(fields[0]),
                fields[1],
                MarketEventKind.codeOf(fields[2]),
                fields[3],
                fields[4].isEmpty() ? null : LocalTime.parse(fields[4]));
    }

    /** time은 조기 폐장의 마감이나 지연 개장의 시작이고 그 국가의 시각이다. 휴장이면 null이다. */
    public record Entry(LocalDate date, String country, MarketEventKind kind, String title, LocalTime time) {}
}
