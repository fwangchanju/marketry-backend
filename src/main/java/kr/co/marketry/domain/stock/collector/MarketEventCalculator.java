package kr.co.marketry.domain.stock.collector;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;

/**
 * 규칙으로 정해지는 일정과 휴장. 휴장일을 모르는 해는 거래일을 알 수 없어 만들지 않는다.
 *
 * <p>id는 사용자의 캘린더가 이미 쓰는 것과 글자까지 같아야 메모와 별이 이어진다.
 */
final class MarketEventCalculator {
    private static final String KOREA = "한국";
    private static final String USA = "미국";
    private static final LocalTime KOREA_CLOSE = LocalTime.of(15, 30);
    private static final LocalTime USA_CLOSE = LocalTime.of(16, 0);
    private static final List<Export> EXPORTS = List.of(
            new Export("monthly-export-overview", 1, "전월 잠정"),
            new Export("monthly-export-first-ten-days", 11, "1~10일 추정"),
            new Export("monthly-export-final", 15, "전월 확정"),
            new Export("monthly-export-first-twenty-days", 21, "1~20일 추정"));

    private MarketEventCalculator() {}

    static List<MarketEvent> calculate(int firstYear, int lastYear) {
        List<MarketEvent> events = new ArrayList<>();
        for (MarketHolidays.Entry entry : MarketHolidays.entries()) {
            events.add(MarketHolidays.toEvent(entry));
        }
        for (int year = firstYear; year <= lastYear; year++) {
            addExports(events, year);
            if (MarketHolidays.covers(KOREA, year)) {
                addExpiries(events, year, KOREA, 2, DayOfWeek.THURSDAY);
                addYearEnd(events, year);
                addDeadlines(events, year);
            }
            if (MarketHolidays.covers(USA, year)) {
                addExpiries(events, year, USA, 3, DayOfWeek.FRIDAY);
                addRebalances(events, year);
            }
        }
        return events;
    }

    /** 수출입은 주말과 휴일에도 그 날짜에 나온다. */
    private static void addExports(List<MarketEvent> events, int year) {
        for (int month = 1; month <= 12; month++) {
            for (Export export : EXPORTS) {
                LocalDate date = LocalDate.of(year, month, export.day());
                events.add(
                        MarketEvent.of(MarketEventKind.EXPORT, export.id(), "수출입", export.detail(), KOREA, date, null));
            }
        }
    }

    /** 휴장일이면 직전 거래일로 당긴다. 선물은 3·6·9·12월에만 만기가 온다. */
    private static void addExpiries(List<MarketEvent> events, int year, String country, int week, DayOfWeek dayOfWeek) {
        for (int month = 1; month <= 12; month++) {
            LocalDate date = tradingDayOnOrBefore(
                    country, LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(week, dayOfWeek)));
            String title = month % 3 == 0 ? "선물·옵션 만기" : "옵션 만기";
            events.add(MarketEvent.of(
                    MarketEventKind.EXPIRY,
                    MarketHolidays.marketId(date, country, "expiry", title),
                    title,
                    null,
                    country,
                    date,
                    MarketHolidays.openTime(country, date)));
        }
    }

    /** MSCI는 2·5·8·11월 마지막 거래일의 미국 마감에 반영한다. 한국 시각으로는 다음 날 새벽이다. */
    private static void addRebalances(List<MarketEvent> events, int year) {
        for (int month = 2; month <= 11; month += 3) {
            LocalDate date = tradingDayOnOrBefore(USA, YearMonth.of(year, month).atEndOfMonth());
            LocalTime close = MarketHolidays.entries().stream()
                    .filter(entry -> entry.kind() == MarketEventKind.EARLY_CLOSE
                            && entry.date().equals(date))
                    .map(MarketHolidays.Entry::time)
                    .findFirst()
                    .orElse(USA_CLOSE);
            events.add(MarketEvent.of(
                    MarketEventKind.MSCI,
                    MarketHolidays.marketId(date, USA, "rebalance", "MSCI 리밸런싱"),
                    "MSCI 리밸런싱",
                    null,
                    USA,
                    date,
                    date.atTime(close).atZone(MarketHolidays.zoneOf(USA)).toOffsetDateTime()));
        }
    }

    /** 결제가 두 거래일 뒤라 그해 마지막 거래일의 2거래일 전 마감까지 사고팔아야 한다. */
    private static void addYearEnd(List<MarketEvent> events, int year) {
        LocalDate date = tradingDayOnOrBefore(KOREA, LocalDate.of(year, 12, 31));
        date = tradingDayOnOrBefore(KOREA, date.minusDays(1));
        date = tradingDayOnOrBefore(KOREA, date.minusDays(1));
        events.add(MarketEvent.of(
                MarketEventKind.YEAR_END,
                MarketHolidays.marketId(date, KOREA, "rebalance", "배당·양도세 마감"),
                "배당·양도세 마감",
                null,
                KOREA,
                date,
                date.atTime(KOREA_CLOSE).atZone(MarketHolidays.zoneOf(KOREA)).toOffsetDateTime()));
    }

    /** 12월 결산법인 기준. 분기·반기 보고서는 45일, 사업보고서는 90일이고 쉬는 날이면 다음 영업일로 미룬다. */
    private static void addDeadlines(List<MarketEvent> events, int year) {
        addDeadline(events, 4, LocalDate.of(year - 1, 12, 31).plusDays(90));
        addDeadline(events, 1, LocalDate.of(year, 3, 31).plusDays(45));
        addDeadline(events, 2, LocalDate.of(year, 6, 30).plusDays(45));
        addDeadline(events, 3, LocalDate.of(year, 9, 30).plusDays(45));
    }

    private static void addDeadline(List<MarketEvent> events, int quarter, LocalDate nominal) {
        LocalDate date = nominal;
        while (MarketHolidays.isClosed(KOREA, date)) {
            date = date.plusDays(1);
        }
        events.add(MarketEvent.of(
                MarketEventKind.DEADLINE,
                "statutory-earnings-%dq".formatted(quarter),
                "%d분기 실적 마감".formatted(quarter),
                null,
                KOREA,
                date,
                null));
    }

    private static LocalDate tradingDayOnOrBefore(String country, LocalDate nominal) {
        LocalDate date = nominal;
        while (MarketHolidays.isClosed(country, date)) {
            date = date.minusDays(1);
        }
        return date;
    }

    private record Export(String id, int day, String detail) {}
}
