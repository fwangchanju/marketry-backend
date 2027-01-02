package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.BankOfKoreaClient;
import kr.co.marketry.domain.stock.client.EventCalendarClient;
import kr.co.marketry.domain.stock.client.LaborStatisticsClient;
import kr.co.marketry.domain.stock.client.PolicyRateClient;
import kr.co.marketry.domain.stock.collector.IndicatorValueCollector;
import kr.co.marketry.domain.stock.collector.MarketEventCollector;
import kr.co.marketry.domain.stock.collector.PolicyRateCollector;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.entity.IntegratedSessions;
import kr.co.marketry.domain.stock.entity.MarketCalendar;
import kr.co.marketry.domain.stock.entity.TradingSession;
import kr.co.marketry.domain.stock.enums.MarketCalendarStatus;
import org.junit.jupiter.api.Test;

class MarketEventServiceTest {
    private final MarketCalendarService calendarService = mock(MarketCalendarService.class);
    private final MarketEventService service = new MarketEventService(
            new MarketEventCollector(
                    mock(EventCalendarClient.class),
                    new IndicatorValueCollector(mock(LaborStatisticsClient.class)),
                    new PolicyRateCollector(mock(PolicyRateClient.class), mock(BankOfKoreaClient.class))),
            calendarService);

    @Test
    void 공지_파일에_없는_지연_개장과_임시_휴장은_한국_시간표로_더한다() {
        LocalDate late = LocalDate.of(2027, 10, 20);
        LocalDate closed = LocalDate.of(2027, 10, 21);
        givenCalendars(
                trading(late, "10:00"), MarketCalendar.create(Country.KR, closed, MarketCalendarStatus.HOLIDAY, null));

        List<MarketEvent> events = service.createResponse(late).events();

        assertThat(koreaIds(events, late)).containsExactly("market:2027-10-20|한국|lateOpen|지연 개장");
        assertThat(koreaIds(events, closed)).containsExactly("market:2027-10-21|한국|closed|휴장");
    }

    @Test
    void 공지된_지연_개장과_주말은_두_번_적지_않는다() {
        LocalDate first = LocalDate.of(2027, 1, 4);
        LocalDate sunday = LocalDate.of(2027, 1, 3);
        givenCalendars(
                trading(first, "10:00"), MarketCalendar.create(Country.KR, sunday, MarketCalendarStatus.HOLIDAY, null));

        List<MarketEvent> events = service.createResponse(sunday).events();

        assertThat(koreaIds(events, first)).hasSize(1);
        assertThat(koreaIds(events, sunday)).isEmpty();
    }

    @Test
    void 기간은_한국_날짜로_양_끝을_포함해_거른다() {
        givenCalendars();

        List<MarketEvent> events = service.getEvents(LocalDate.of(2027, 1, 28), LocalDate.of(2027, 1, 28))
                .events();

        assertThat(events).extracting(MarketEvent::title).containsExactly("FOMC", "PCE");
    }

    private void givenCalendars(MarketCalendar... calendars) {
        when(calendarService.findByCountryAndDateIn(eq(Country.KR), any()))
                .thenReturn(List.of(calendars).stream()
                        .collect(Collectors.toMap(MarketCalendar::getDate, Function.identity())));
    }

    private static MarketCalendar trading(LocalDate date, String open) {
        TradingSession regular = new TradingSession(
                OffsetDateTime.parse(date + "T" + open + ":00+09:00"),
                null,
                null,
                OffsetDateTime.parse(date + "T15:30:00+09:00"));
        return MarketCalendar.create(
                Country.KR, date, MarketCalendarStatus.TRADING_DAY, new IntegratedSessions(null, regular, null));
    }

    private static List<String> koreaIds(List<MarketEvent> events, LocalDate date) {
        return events.stream()
                .filter(event -> event.id().startsWith("market:" + date + "|한국"))
                .map(MarketEvent::id)
                .toList();
    }
}
