package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.client.QuoteSource.ExtendedQuote;
import kr.co.marketry.domain.stock.client.QuoteSource.PricePoint;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuote;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasIndexQuoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TaiwanIndexCollectorTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);
    private static final LocalDate PREVIOUS = LocalDate.of(2026, 12, 23);
    private static final Instant AFTER_CLOSE = taipei(TODAY, 14, 0);

    private final QuoteSource source = mock(QuoteSource.class);
    private final MarketIndexDailyRepository closes = mock(MarketIndexDailyRepository.class);
    private final OverseasIndexQuoteRepository quotes = mock(OverseasIndexQuoteRepository.class);
    private final List<OverseasIndexQuote> saved = new ArrayList<>();
    private TaiwanIndexCollector collector;

    @BeforeEach
    void setUp() {
        when(source.sourceName()).thenReturn("test");
        when(source.maxBatchSize()).thenReturn(1);
        when(closes.findByIdMarketAndIdTradeDateBetweenOrderByIdTradeDateAsc(eq("TAIEX"), any(), any()))
                .thenReturn(List.of(close(PREVIOUS, "37271.13")));
        when(quotes.saveAll(any())).thenAnswer(call -> {
            call.<Iterable<OverseasIndexQuote>>getArgument(0).forEach(saved::add);
            return List.of();
        });
        collector = new TaiwanIndexCollector(
                QuoteSources.of(source), new TaiwanPreviousClose(QuoteSources.of(source), closes), quotes);
    }

    @Test
    void 등락률은_야후_전일_종가가_아니라_거래소_전_거래일_종가로_구한다() {
        yahooReturns(point(TODAY, 9, 0, "37874.51"), point(TODAY, 13, 30, "38040.02"));

        assertThat(collector.collect(AFTER_CLOSE)).isEqualTo(2);

        assertThat(saved.getFirst().getId().getSnapshotTime()).isEqualTo(TODAY.atTime(9, 5));
        assertThat(saved.getLast().getId().getSnapshotTime()).isEqualTo(TODAY.atTime(13, 30));
        assertThat(saved.getLast().getLastValue()).isEqualByComparingTo("37271.13");
        assertThat(saved.getLast().getChangeRate()).isEqualByComparingTo("2.06");
    }

    @Test
    void 마감_칸은_13시_30분_하나로_합치고_뒤의_값을_쓴다() {
        var values = TaiwanIndexCollector.valuesOf(
                List.of(point(TODAY, 13, 25, "38000"), point(TODAY, 13, 30, "38040")), TODAY, AFTER_CLOSE);

        assertThat(values).hasSize(1);
        assertThat(values.get(TODAY.atTime(13, 30))).isEqualByComparingTo("38040");
    }

    @Test
    void 아직_끝나지_않은_칸은_저장하지_않는다() {
        var values = TaiwanIndexCollector.valuesOf(
                List.of(point(TODAY, 9, 0, "1"), point(TODAY, 9, 5, "2")), TODAY, taipei(TODAY, 9, 7));

        assertThat(values).containsOnlyKeys(TODAY.atTime(9, 5));
    }

    @Test
    void 응답_끝의_실시간_값은_5분_칸이_아니므로_저장하지_않는다() {
        PricePoint live = new PricePoint(taipei(TODAY, 11, 21).plusSeconds(55), new BigDecimal("3"));

        var values = TaiwanIndexCollector.valuesOf(
                List.of(point(TODAY, 11, 15, "1"), point(TODAY, 11, 20, "2"), live), TODAY, taipei(TODAY, 11, 42));

        assertThat(values).containsOnlyKeys(TODAY.atTime(11, 20), TODAY.atTime(11, 25));
    }

    @Test
    void 휴장일에_온_앞_거래일_값은_저장하지_않는다() {
        yahooReturns(point(PREVIOUS, 9, 0, "37000"));

        assertThat(collector.collect(AFTER_CLOSE)).isZero();

        verify(quotes, never()).saveAll(any());
    }

    @Test
    void 켜질_때는_휴장일이나_밤에도_가장_최근_거래일_값을_그_앞_거래일_종가로_저장한다() {
        yahooReturns(point(TODAY, 9, 0, "37874.51"), point(TODAY, 13, 30, "38040.02"));

        assertThat(collector.collectLatest(taipei(TODAY.plusDays(2), 3, 0))).isEqualTo(2);

        verify(closes).findByIdMarketAndIdTradeDateBetweenOrderByIdTradeDateAsc(eq("TAIEX"), any(), eq(PREVIOUS));
        assertThat(saved.getLast().getId().getSnapshotTime()).isEqualTo(TODAY.atTime(13, 30));
        assertThat(saved.getLast().getChangeRate()).isEqualByComparingTo("2.06");
    }

    @Test
    void 켜질_때_받은_값이_없으면_저장하지_않는다() {
        yahooReturns();

        assertThat(collector.collectLatest(AFTER_CLOSE)).isZero();

        verify(quotes, never()).saveAll(any());
    }

    @Test
    void 전_거래일_종가를_아직_못_받았으면_저장하지_않고_실패로_알린다() {
        yahooReturns(point(TODAY, 9, 0, "37874"));
        when(closes.findByIdMarketAndIdTradeDateBetweenOrderByIdTradeDateAsc(eq("TAIEX"), any(), any()))
                .thenReturn(List.of(close(LocalDate.of(2026, 12, 22), "38667.49")));
        BigDecimal value = BigDecimal.ONE;
        when(source.fetchDailyBars(any(), any(), any()))
                .thenReturn(List.of(new DailyBar(PREVIOUS, value, value, value, value, 0)));

        assertThatThrownBy(() -> collector.collect(AFTER_CLOSE)).hasMessageContaining("2026-12-22");

        verify(quotes, never()).saveAll(any());
    }

    @Test
    void 야후에_전_거래일_종가가_비어_있어도_저장해_둔_종가로_구한다() {
        yahooReturns(point(TODAY, 9, 0, "37874.51"));
        BigDecimal value = BigDecimal.ONE;
        // 야후는 물은 기간의 종가가 모두 비면 일봉 없이 답한다.
        when(source.fetchDailyBars(any(), any(), any())).thenAnswer(call -> {
            if (call.<LocalDate>getArgument(1).isBefore(PREVIOUS)) {
                return List.of(new DailyBar(PREVIOUS.minusDays(1), value, value, value, value, 0));
            }
            throw new IllegalStateException("야후 응답에 일봉이 없습니다: ^TWII");
        });

        assertThat(collector.collect(AFTER_CLOSE)).isEqualTo(1);

        assertThat(saved.getFirst().getLastValue()).isEqualByComparingTo("37271.13");
    }

    @Test
    void 응답에_지수가_없으면_실패다() {
        when(source.fetchIntradayQuotes(any())).thenReturn(List.of());

        assertThatThrownBy(() -> collector.collect(AFTER_CLOSE)).isInstanceOf(IllegalStateException.class);
    }

    private void yahooReturns(PricePoint... prices) {
        when(source.fetchIntradayQuotes(any()))
                .thenReturn(List.of(new ExtendedQuote("TAIEX", new BigDecimal("39520.70"), null, List.of(prices))));
    }

    private static PricePoint point(LocalDate day, int hour, int minute, String price) {
        return new PricePoint(taipei(day, hour, minute), new BigDecimal(price));
    }

    private static Instant taipei(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute).toInstant(ZoneOffset.ofHours(8));
    }

    private static MarketIndexDaily close(LocalDate day, String value) {
        BigDecimal price = new BigDecimal(value);
        return MarketIndexDaily.create("TAIEX", day, price, price, price, price, 0L, null, LocalDateTime.MIN);
    }
}
