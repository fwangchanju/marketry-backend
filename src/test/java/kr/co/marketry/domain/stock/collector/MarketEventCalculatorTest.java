package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import org.junit.jupiter.api.Test;

class MarketEventCalculatorTest {
    private final List<MarketEvent> events = MarketEventCalculator.calculate(2026, 2028);

    @Test
    void 만기가_휴장일이면_직전_거래일로_당긴다() {
        // 2027년 5월 둘째 목요일(13일)은 부처님오신날, 3월 셋째 금요일은 평일이다.
        assertThat(ids(MarketEventKind.EXPIRY))
                .contains(
                        "market:2027-05-12|한국|expiry|옵션 만기",
                        "market:2027-03-11|한국|expiry|선물·옵션 만기",
                        "market:2027-03-19|미국|expiry|선물·옵션 만기",
                        "market:2027-06-17|미국|expiry|선물·옵션 만기");
    }

    @Test
    void MSCI는_마지막_거래일의_미국_마감을_한국_시각으로_적는다() {
        MarketEvent event = find("market:2027-05-28|미국|rebalance|MSCI 리밸런싱");

        assertThat(event.koreaTime()).hasToString("2027-05-29T05:00+09:00");
        assertThat(event.koreaDate()).isEqualTo("2027-05-29");
    }

    @Test
    void 배당_마감은_그해_마지막_거래일의_2거래일_전이다() {
        // 2027년은 12월 31일이 휴장이라 30일이 마지막 거래일이다.
        assertThat(find("market:2027-12-28|한국|rebalance|배당·양도세 마감").koreaTime()).hasToString("2027-12-28T15:30+09:00");
        assertThat(ids(MarketEventKind.YEAR_END)).hasSize(2);
    }

    @Test
    void 실적_마감이_쉬는_날이면_다음_영업일로_미룬다() {
        List<LocalDate> dates = events.stream()
                .filter(event ->
                        event.kind() == MarketEventKind.DEADLINE && event.date().getYear() == 2027)
                .map(MarketEvent::date)
                .toList();

        // 5월 15일은 토요일, 8월 14일은 토요일이고 16일은 대체공휴일, 11월 14일은 일요일이다.
        assertThat(dates)
                .containsExactly(
                        LocalDate.of(2027, 3, 31),
                        LocalDate.of(2027, 5, 17),
                        LocalDate.of(2027, 8, 17),
                        LocalDate.of(2027, 11, 15));
    }

    @Test
    void 미국_조기_폐장은_다음_날_새벽이고_번호는_캘린더의_열쇠와_같다() {
        MarketEvent event = find("market:2027-11-26|미국|earlyClose|익일 03:00 폐장");

        assertThat(event.title()).isEqualTo("추수감사절 다음 날 (조기 폐장)");
        assertThat(event.koreaTime()).hasToString("2027-11-27T03:00+09:00");
    }

    @Test
    void 휴장과_만기는_그_시장이_열리는_한국_시각에_적는다() {
        assertThat(koreaTime(MarketEventKind.CLOSED, "일본", "2027-01-11")).isEqualTo("2027-01-11T09:00+09:00");
        assertThat(koreaTime(MarketEventKind.CLOSED, "대만", "2027-02-04")).isEqualTo("2027-02-04T10:00+09:00");
        assertThat(koreaTime(MarketEventKind.CLOSED, "중국", "2027-02-05")).isEqualTo("2027-02-05T10:30+09:00");
        assertThat(koreaTime(MarketEventKind.CLOSED, "미국", "2027-01-18")).isEqualTo("2027-01-18T23:30+09:00");
        assertThat(koreaTime(MarketEventKind.EXPIRY, "한국", "2027-01-14")).isEqualTo("2027-01-14T09:00+09:00");
        assertThat(koreaTime(MarketEventKind.EXPIRY, "미국", "2027-06-17")).isEqualTo("2027-06-17T22:30+09:00");
    }

    @Test
    void 수출입과_실적_마감은_시각이_없다() {
        assertThat(events.stream()
                        .filter(event ->
                                event.kind() == MarketEventKind.EXPORT || event.kind() == MarketEventKind.DEADLINE))
                .isNotEmpty()
                .allMatch(event -> event.koreaTime() == null && event.allDay());
    }

    @Test
    void 휴장일을_모르는_해는_거래일_일정을_만들지_않는다() {
        assertThat(events.stream().filter(event -> event.date().getYear() == 2028))
                .isNotEmpty()
                .allMatch(event -> event.kind() == MarketEventKind.EXPORT);
    }

    private List<String> ids(MarketEventKind kind) {
        return events.stream()
                .filter(event -> event.kind() == kind)
                .map(MarketEvent::id)
                .toList();
    }

    private String koreaTime(MarketEventKind kind, String country, String date) {
        return events.stream()
                .filter(event -> event.kind() == kind
                        && event.country().equals(country)
                        && event.date().equals(LocalDate.parse(date)))
                .findFirst()
                .orElseThrow()
                .koreaTime()
                .toString();
    }

    private MarketEvent find(String id) {
        return events.stream()
                .filter(event -> event.id().equals(id))
                .findFirst()
                .orElseThrow();
    }
}
