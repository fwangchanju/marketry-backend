package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import org.junit.jupiter.api.Test;

class EconomicEventsTest {
    private static final List<MarketEvent> BASE = ecb("2027-02-04", "2027-03-18", "2027-04-29", "2027-06-10");

    @Test
    void 날짜가_바뀐_회의는_새_id에_옛_id를_잇는다() {
        List<MarketEvent> merged =
                EconomicEvents.merge(BASE, ecb("2027-02-04", "2027-03-19", "2027-04-29", "2027-06-10"));

        assertThat(merged).hasSize(4).noneMatch(MarketEvent::cancelled);
        assertThat(find(merged, "ecb:2027-03-19").previousIds()).containsExactly("ecb:2027-03-18");
    }

    @Test
    void 대신할_회의가_없이_사라지면_취소로_남긴다() {
        List<MarketEvent> merged =
                EconomicEvents.merge(BASE, ecb("2027-02-04", "2027-04-29", "2027-06-10", "2027-12-16"));

        assertThat(find(merged, "ecb:2027-03-18").cancelled()).isTrue();
        assertThat(find(merged, "ecb:2027-12-16").previousIds()).isEmpty();
    }

    @Test
    void 출처가_지난_회의를_지워도_취소로_보지_않는다() {
        List<MarketEvent> merged = EconomicEvents.merge(BASE, ecb("2027-04-29", "2027-06-10"));

        assertThat(merged).hasSize(4).noneMatch(MarketEvent::cancelled);
    }

    @Test
    void 비었거나_절반_넘게_사라지면_받지_못한_것으로_본다() {
        assertThatThrownBy(() -> EconomicEvents.merge(BASE, List.of())).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> EconomicEvents.merge(BASE, ecb("2027-02-04"))).isInstanceOf(BadRequestException.class);
    }

    private static List<MarketEvent> ecb(String... dates) {
        return Stream.of(dates)
                .map(date -> MarketEvent.release(MarketEventKind.ECB, LocalDate.parse(date)))
                .toList();
    }

    private static MarketEvent find(List<MarketEvent> events, String id) {
        return events.stream()
                .filter(event -> event.id().equals(id))
                .findFirst()
                .orElseThrow();
    }
}
