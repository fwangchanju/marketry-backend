package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.DayPrice;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.IndexBar;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.PriceEvent;
import kr.co.marketry.domain.stock.service.TaiwanQuoteWriter;
import org.junit.jupiter.api.Test;

class TaiwanQuoteCollectorTest {
    private static final LocalDate FIRST = LocalDate.of(2026, 12, 7);
    private static final Map<String, DayPrice> PRICES = Map.of("2330", DayPrice.NOT_TRADED);

    private final TaiwanExchangeClient client = mock(TaiwanExchangeClient.class);
    private final TaiwanQuoteWriter writer = mock(TaiwanQuoteWriter.class);
    private final TaiwanQuoteCollector collector = new TaiwanQuoteCollector(client, writer);

    @Test
    void 과거_시세가_없으면_매일_수집은_아무것도_하지_않는다() {
        when(writer.lastSavedDay()).thenReturn(Optional.empty());

        assertThat(collector.collectNew().savedDays()).isEmpty();
        verifyNoInteractions(client);
    }

    @Test
    void 오늘_시세를_저장했으면_거래소를_부르지_않는다() {
        when(writer.lastSavedDay()).thenReturn(Optional.of(KstClock.now().toLocalDate()));

        assertThat(collector.collectNew().savedDays()).isEmpty();
        verifyNoInteractions(client);
    }

    @Test
    void 저장한_다음_날부터_순서대로_받고_그날의_기준가만_넘긴다() {
        PriceEvent event = new PriceEvent(FIRST.plusDays(2), "2330", BigDecimal.TEN, BigDecimal.ONE);
        when(writer.lastSavedDay()).thenReturn(Optional.of(FIRST));
        when(client.fetchIndexBars(YearMonth.of(2026, 12)))
                .thenReturn(List.of(bar(FIRST), bar(FIRST.plusDays(1)), bar(FIRST.plusDays(2))));
        when(client.fetchPriceEvents(FIRST.plusDays(1), FIRST.plusDays(2))).thenReturn(List.of(event));
        when(client.fetchDayPrices(any())).thenReturn(PRICES);

        var result = collector.collect(FIRST, FIRST.plusDays(2), ignored -> {});

        assertThat(result.savedDays()).containsExactly(FIRST.plusDays(1), FIRST.plusDays(2));
        verify(writer).save(bar(FIRST.plusDays(1)), PRICES, List.of());
        verify(writer).save(bar(FIRST.plusDays(2)), PRICES, List.of(event));
    }

    @Test
    void 쉬는_날에_잡힌_기준가는_다음_거래일에_적용한다() {
        PriceEvent event = new PriceEvent(FIRST.plusDays(1), "2330", BigDecimal.TEN, BigDecimal.ONE);
        when(writer.lastSavedDay()).thenReturn(Optional.of(FIRST));
        when(client.fetchIndexBars(YearMonth.of(2026, 12))).thenReturn(List.of(bar(FIRST), bar(FIRST.plusDays(2))));
        when(client.fetchPriceEvents(FIRST.plusDays(1), FIRST.plusDays(2))).thenReturn(List.of(event));
        when(client.fetchDayPrices(any())).thenReturn(PRICES);

        collector.collect(FIRST, FIRST.plusDays(2), ignored -> {});

        verify(writer).save(bar(FIRST.plusDays(2)), PRICES, List.of(event));
    }

    @Test
    void 거래일인데_종목_시세가_없으면_기다리는_상태로_끝낸다() {
        when(writer.lastSavedDay()).thenReturn(Optional.empty());
        when(client.fetchIndexBars(any())).thenReturn(List.of(bar(FIRST)));
        when(client.fetchDayPrices(any())).thenReturn(Map.of());

        var result = collector.collect(FIRST, FIRST, ignored -> {});

        assertThat(result.waiting()).isTrue();
        assertThat(result.savedDays()).isEmpty();
    }

    private static IndexBar bar(LocalDate date) {
        return new IndexBar(date, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, 1);
    }
}
