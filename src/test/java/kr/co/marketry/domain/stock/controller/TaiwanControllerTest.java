package kr.co.marketry.domain.stock.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.service.PublishedClassificationService;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Category;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Classification;
import kr.co.marketry.domain.stock.collector.TaiwanStocks;
import kr.co.marketry.domain.stock.service.DayFlowService;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService;
import kr.co.marketry.domain.stock.service.OverseasIndexQuoteService;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService.Quote;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService.QuoteSnapshot;
import org.junit.jupiter.api.Test;

class TaiwanControllerTest {
    private static final Quote QUOTE =
            new Quote("2330", BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN, null);

    private final OverseasStockQuoteService quotes = mock(OverseasStockQuoteService.class);
    private final PublishedClassificationService published = mock(PublishedClassificationService.class);
    private final TaiwanController controller = new TaiwanController(
            quotes,
            mock(DayFlowService.class),
            new TaiwanStocks(new ByteArrayInputStream(
                    "code,market,name,industry,shares,a,b,c,ko\n2330,TWSE,TSMC,반도체,100,반도체,파운드리,,티에스엠씨\n6488,TPEX,GWC,반도체,100,반도체,반도체 소재,웨이퍼,글로벌웨이퍼스\n2882,TWSE,CATHAY FHC,금융,100,금융,,,캐세이금융\n"
                            .getBytes(StandardCharsets.UTF_8))),
            published,
            mock(OverseasIndexCloseService.class),
            mock(OverseasIndexQuoteService.class));

    @Test
    void 시세는_대만_시장으로_조회한다() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 9, 14, 30);
        QuoteSnapshot snapshot = new QuoteSnapshot(time, List.of());
        when(quotes.findQuotes("TAIWAN", time)).thenReturn(snapshot);

        assertThat(controller.findQuotes(time).getBody()).isEqualTo(snapshot);
    }

    @Test
    void 지난_날짜_시세는_서버_앞이_보관한다() {
        assertThat(cacheControlOf(KstClock.now().minusDays(1))).contains("s-maxage=600");
    }

    @Test
    void 오늘_시세는_종가로_바뀔_수_있어_보관하지_않는다() {
        assertThat(cacheControlOf(KstClock.now())).isNull();
    }

    @Test
    void 빈_시세와_최신_시세는_보관하지_않는다() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 9, 13, 30);
        when(quotes.findQuotes("TAIWAN", time)).thenReturn(new QuoteSnapshot(time, List.of()));
        when(quotes.findQuotes("TAIWAN", null)).thenReturn(new QuoteSnapshot(time, List.of(QUOTE)));

        assertThat(controller.findQuotes(time).getHeaders().getCacheControl()).isNull();
        assertThat(controller.findQuotes(null).getHeaders().getCacheControl()).isNull();
    }

    private String cacheControlOf(LocalDateTime time) {
        when(quotes.findQuotes("TAIWAN", time)).thenReturn(new QuoteSnapshot(time, List.of(QUOTE)));
        return controller.findQuotes(time).getHeaders().getCacheControl();
    }

    @Test
    void 업종은_거래소_업종_한_단계다() {
        assertThat(controller.findCategories(TaiwanController.Source.EXCHANGE))
                .containsExactly(new Category(1L, null, "금융", null, null), new Category(2L, null, "반도체", null, null));
        assertThat(controller
                        .findClassifications(TaiwanController.Source.EXCHANGE)
                        .get("6488")
                        .sector())
                .isEqualTo("반도체");
        assertThat(controller
                        .findClassifications(TaiwanController.Source.EXCHANGE)
                        .get("6488")
                        .industry())
                .isNull();
    }

    @Test
    void 종목_목록은_상장과_장외를_구분한다() {
        assertThat(controller.findStocks())
                .contains(
                        new TaiwanController.StockInfo("2330", "TSMC", TaiwanStocks.Listing.TWSE, "반도체"),
                        new TaiwanController.StockInfo("6488", "GWC", TaiwanStocks.Listing.TPEX, "반도체"));
    }

    @Test
    void MARKETRY_분류는_대중소_단계로_준다() {
        assertThat(controller.findCategories(TaiwanController.Source.MARKETRY))
                .containsExactly(
                        new Category(1L, null, "금융", null, null),
                        new Category(2L, null, "반도체", null, null),
                        new Category(3L, 2L, "반도체 소재", null, null),
                        new Category(4L, 3L, "웨이퍼", null, null),
                        new Category(5L, 2L, "파운드리", null, null));
        var classification =
                controller.findClassifications(TaiwanController.Source.MARKETRY).get("6488");
        assertThat(classification.industry()).isEqualTo("반도체 소재");
        assertThat(classification.subIndustry()).isEqualTo("웨이퍼");
    }

    @Test
    void 관리자가_올린_분류가_있으면_MARKETRY는_그것을_주고_거래소_업종은_그대로다() {
        Category category = new Category(7L, null, "새 업종", null, null);
        Classification classification = new Classification("새 업종", null, null);
        when(published.findCategories(ClassificationMarket.TAIWAN)).thenReturn(List.of(category));
        when(published.findClassifications(ClassificationMarket.TAIWAN)).thenReturn(Map.of("2330", classification));

        assertThat(controller.findCategories(TaiwanController.Source.MARKETRY)).containsExactly(category);
        assertThat(controller.findClassifications(TaiwanController.Source.MARKETRY))
                .containsExactly(Map.entry("2330", classification));
        assertThat(controller.findCategories(TaiwanController.Source.EXCHANGE)).hasSize(2);
    }
}
