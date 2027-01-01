package kr.co.marketry.domain.stock.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.stock.collector.MarketEventCollector;
import kr.co.marketry.domain.stock.collector.MarketHolidays;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.dto.MarketEventResponse;
import kr.co.marketry.domain.stock.entity.MarketCalendar;
import kr.co.marketry.domain.stock.enums.MarketCalendarStatus;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** HOME과 사용자의 캘린더가 함께 쓰는 일정표. 누구에게나 같아 1분 동안 메모리에 둔다. */
@Service
@RequiredArgsConstructor
public class MarketEventService {
    private static final String CACHE_KEY = "events";
    private static final String KOREA = "한국";
    private static final LocalTime REGULAR_OPEN = LocalTime.of(9, 0);
    // 한국 시간표는 다음 거래일까지만 온다. 긴 연휴를 건너도 닿는 넉넉한 날수다.
    private static final int TIMETABLE_DAYS = 14;

    private final MarketEventCollector collector;
    private final MarketCalendarService marketCalendarService;
    private final Cache<String, MarketEventResponse> cache =
            Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(1)).build();

    /** from·to는 한국 날짜이고 둘 다 포함한다. null이면 그쪽 끝까지 준다. */
    public MarketEventResponse getEvents(LocalDate from, LocalDate to) {
        MarketEventResponse all =
                cache.get(CACHE_KEY, key -> createResponse(KstClock.now().toLocalDate()));
        return new MarketEventResponse(
                all.kinds(),
                all.events().stream()
                        .filter(event -> from == null || event.koreaDate().isBefore(from) == false)
                        .filter(event -> to == null || event.koreaDate().isAfter(to) == false)
                        .toList());
    }

    MarketEventResponse createResponse(LocalDate today) {
        List<MarketEvent> events = new ArrayList<>(collector.findEvents(today));
        events.addAll(findUnannounced(today));
        events.sort(Comparator.comparing(MarketEvent::koreaDate));
        return new MarketEventResponse(collector.findStatuses(events), List.copyOf(events));
    }

    /** 미리 적어 둔 공지에 없지만 매일 아침 받는 한국 시간표로 알게 된 휴장과 지연 개장. */
    private List<MarketEvent> findUnannounced(LocalDate today) {
        Map<LocalDate, MarketCalendar> calendars = marketCalendarService.findByCountryAndDateIn(
                Country.KR, today.datesUntil(today.plusDays(TIMETABLE_DAYS)).toList());
        List<MarketEvent> events = new ArrayList<>();
        for (MarketCalendar calendar : calendars.values()) {
            LocalDate date = calendar.getDate();
            if (MarketHolidays.isClosed(KOREA, date)) {
                continue;
            }
            if (calendar.getStatus() == MarketCalendarStatus.HOLIDAY) {
                events.add(MarketHolidays.toEvent(
                        new MarketHolidays.Entry(date, KOREA, MarketEventKind.CLOSED, "휴장", null)));
                continue;
            }
            LocalTime open = regularOpen(calendar);
            boolean isAnnounced = MarketHolidays.entries().stream()
                    .anyMatch(entry -> entry.country().equals(KOREA)
                            && entry.kind() == MarketEventKind.LATE_OPEN
                            && entry.date().equals(date));
            if (open.isAfter(REGULAR_OPEN) && isAnnounced == false) {
                events.add(MarketHolidays.toEvent(
                        new MarketHolidays.Entry(date, KOREA, MarketEventKind.LATE_OPEN, "지연 개장", open)));
            }
        }
        return events;
    }

    private LocalTime regularOpen(MarketCalendar calendar) {
        if (calendar.getStatus() != MarketCalendarStatus.TRADING_DAY
                || calendar.getIntegrated() == null
                || calendar.getIntegrated().regularMarket() == null) {
            return REGULAR_OPEN;
        }
        return calendar.getIntegrated()
                .regularMarket()
                .startTime()
                .atZoneSameInstant(Zone.KST.zoneId())
                .toLocalTime();
    }
}
