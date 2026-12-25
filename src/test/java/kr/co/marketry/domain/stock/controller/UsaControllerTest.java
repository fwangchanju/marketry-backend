package kr.co.marketry.domain.stock.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.auth.enums.Role;
import kr.co.marketry.domain.auth.service.AuthenticatedUserPrincipal;
import kr.co.marketry.domain.stock.collector.UsaConstituents;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService.QuoteSnapshot;
import kr.co.marketry.domain.stock.service.UsaStockKoreanNameService;
import org.junit.jupiter.api.Test;

class UsaControllerTest {
    private final AuthenticatedUserPrincipal principal = new AuthenticatedUserPrincipal(1L, Role.USER);
    private final OverseasStockQuoteService quotes = mock(OverseasStockQuoteService.class);
    private final OverseasIndexCloseService indexCloses = mock(OverseasIndexCloseService.class);
    private final UsaStockKoreanNameService names = mock(UsaStockKoreanNameService.class);
    private final UsaConstituents constituents = new UsaConstituents(new ByteArrayInputStream(
            "symbol,name,date_added\nAAPL,Apple Inc.,1982-11-30\nXYZ,\"Block, Inc.\",2025-07-23\n"
                    .getBytes(StandardCharsets.UTF_8)));
    private final UsaController controller = new UsaController(
            quotes,
            mock(kr.co.marketry.domain.stock.service.DayFlowService.class),
            mock(kr.co.marketry.domain.mine.service.PublishedClassificationService.class),
            constituents,
            indexCloses,
            mock(kr.co.marketry.domain.stock.service.OverseasIndexQuoteService.class),
            names);

    @Test
    void 일반_회원도_미국_조회를_받는다() {
        when(names.findAll()).thenReturn(java.util.Map.of("AAPL", "애플"));

        assertThat(controller.findStockNames(principal)).containsEntry("AAPL", "애플");
    }

    @Test
    void 한글_이름은_특별_회원에게_서비스_값을_그대로_준다() {
        when(names.findAll()).thenReturn(java.util.Map.of("AAPL", "애플"));

        assertThat(controller.findStockNames(principal)).containsEntry("AAPL", "애플");
    }

    @Test
    void 시세는_미국_시장으로_조회한다() {
        LocalDateTime time = LocalDateTime.of(2026, 11, 12, 16, 0);
        QuoteSnapshot snapshot = new QuoteSnapshot(time, List.of());
        when(quotes.findQuotes("USA", time)).thenReturn(snapshot);

        assertThat(controller.findQuotes(principal, time).getBody()).isEqualTo(snapshot);
    }

    @Test
    void 지난_시각_시세는_서버_앞이_10분_보관하게_한다() {
        LocalDateTime time = LocalDateTime.of(2026, 11, 12, 10, 0);
        QuoteSnapshot snapshot = new QuoteSnapshot(time, List.of(quote()));
        when(quotes.findQuotes("USA", time)).thenReturn(snapshot);

        assertThat(controller.findQuotes(principal, time).getHeaders().getCacheControl())
                .isEqualTo("max-age=0, public, s-maxage=600");
    }

    @Test
    void 최신_시세와_빈_시세는_보관하지_않는다() {
        LocalDateTime time = LocalDateTime.of(2026, 11, 12, 10, 0);
        when(quotes.findQuotes("USA", null)).thenReturn(new QuoteSnapshot(time, List.of(quote())));
        when(quotes.findQuotes("USA", time)).thenReturn(new QuoteSnapshot(time, List.of()));

        assertThat(controller.findQuotes(principal, null).getHeaders().getCacheControl())
                .isNull();
        assertThat(controller.findQuotes(principal, time).getHeaders().getCacheControl())
                .isNull();
    }

    private static OverseasStockQuoteService.Quote quote() {
        return new OverseasStockQuoteService.Quote(
                "AAPL",
                java.math.BigDecimal.TEN,
                java.math.BigDecimal.ONE,
                java.math.BigDecimal.ONE,
                java.math.BigDecimal.TEN,
                true);
    }

    @Test
    void 종목_목록은_티커와_영문_이름을_돌려준다() {
        assertThat(controller.findStocks(principal))
                .containsExactly(
                        new UsaController.StockInfo("AAPL", "Apple Inc.", false),
                        new UsaController.StockInfo("XYZ", "Block, Inc.", false));
    }

    @Test
    void 직전_거래일은_미국_시장으로_조회한다() {
        when(quotes.findPreviousTradingDay("USA", LocalDate.of(2026, 11, 12))).thenReturn(LocalDate.of(2026, 11, 11));

        assertThat(controller.findPreviousTradingDay(principal, LocalDate.of(2026, 11, 12)))
                .isEqualTo(LocalDate.of(2026, 11, 11));
    }

    @Test
    void 지수_종가는_에스앤피500으로_조회한다() {
        var closes = List.of(
                new OverseasIndexCloseService.IndexClose(LocalDate.of(2026, 11, 12), new java.math.BigDecimal("7000")));
        when(indexCloses.findCloses("SP500", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 12)))
                .thenReturn(closes);

        assertThat(controller.findIndexCloses(principal, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 12)))
                .isEqualTo(closes);
    }
}
