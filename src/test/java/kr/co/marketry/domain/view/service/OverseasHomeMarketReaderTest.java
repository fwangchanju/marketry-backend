package kr.co.marketry.domain.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.service.PublishedClassificationService;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Category;
import kr.co.marketry.domain.mine.service.PublishedClassificationService.Classification;
import kr.co.marketry.domain.stock.collector.TaiwanStocks;
import kr.co.marketry.domain.stock.collector.UsaConstituents;
import kr.co.marketry.domain.stock.service.JapanStockKoreanNameService;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService;
import kr.co.marketry.domain.stock.service.OverseasIndexCloseService.IndexClose;
import kr.co.marketry.domain.stock.service.OverseasIndexQuoteService;
import kr.co.marketry.domain.stock.service.OverseasIndexQuoteService.IndexQuote;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService.Quote;
import kr.co.marketry.domain.stock.service.OverseasStockQuoteService.QuoteSnapshot;
import kr.co.marketry.domain.stock.service.UsaStockKoreanNameService;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeGroup;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeMarket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OverseasHomeMarketReaderTest {
    private static final HomeSummarySettings SETTINGS = HomeSummarySettings.from(Map.of());
    // 화면 목록에 있는 일본 종목 둘과, 시세만 받고 화면에는 없는 코드 하나.
    private static final String NTT = "9432";
    private static final String TOKYO_ELECTRON = "8035";
    private static final String OFF_SCREEN = "0000";

    private final OverseasStockQuoteService quoteService = mock(OverseasStockQuoteService.class);
    private final PublishedClassificationService classificationService = mock(PublishedClassificationService.class);
    private final OverseasIndexQuoteService indexQuoteService = mock(OverseasIndexQuoteService.class);
    private final OverseasIndexCloseService indexCloseService = mock(OverseasIndexCloseService.class);
    private final OverseasHomeMarketReader reader = new OverseasHomeMarketReader(
            quoteService,
            classificationService,
            indexQuoteService,
            indexCloseService,
            mock(JapanStockKoreanNameService.class),
            mock(UsaStockKoreanNameService.class),
            new UsaConstituents(),
            new TaiwanStocks(),
            new HomePastRateCache());

    @BeforeEach
    void stubClassification() {
        when(classificationService.findCategories(any()))
                .thenReturn(List.of(category(1, "통신"), category(2, "반도체"), category(3, "미분류")));
        when(classificationService.findClassifications(any()))
                .thenReturn(Map.of(
                        NTT,
                        new Classification("통신", null, null),
                        TOKYO_ELECTRON,
                        new Classification("반도체", null, null),
                        "AAPL",
                        new Classification("반도체", null, null)));
    }

    @Test
    void 일본은_오늘_아직_전일_종가_그대로인_종목과_화면_밖_종목을_뺀다() {
        LocalDateTime previousClose = LocalDateTime.of(2026, 12, 29, 15, 30);
        LocalDateTime live = LocalDateTime.of(2026, 12, 30, 9, 5);
        when(quoteService.findPreviousTradingDay("JAPAN", live.toLocalDate())).thenReturn(previousClose.toLocalDate());
        stubQuotes(
                ClassificationMarket.JAPAN,
                Map.of(
                        previousClose, List.of(quote(NTT, "100", "1.5"), quote(TOKYO_ELECTRON, "100", "2")),
                        live,
                                List.of(
                                        quote(NTT, "100", "1.5"),
                                        quote(TOKYO_ELECTRON, "103", "3"),
                                        quote(OFF_SCREEN, "100", "9"))),
                live);

        HomeMarket today = reader.read(ClassificationMarket.JAPAN, SETTINGS, live.plusMinutes(2));
        HomeMarket nextDay = reader.read(ClassificationMarket.JAPAN, SETTINGS, live.plusDays(1));

        assertThat(today.groups()).extracting(HomeGroup::name).containsExactly("반도체");
        assertThat(nextDay.groups()).extracting(HomeGroup::name).containsExactlyInAnyOrder("반도체", "통신");
    }

    @Test
    void 월초에_그달_마감이_없으면_지난달_1위를_보이고_마감하면_이번_달로_바꾼다() {
        LocalDateTime december = LocalDateTime.of(2026, 12, 30, 15, 30);
        LocalDateTime opening = LocalDateTime.of(2027, 1, 5, 9, 5);
        LocalDateTime closing = LocalDateTime.of(2027, 1, 5, 15, 30);
        List<Quote> quotes = List.of(quote(NTT, "102", "2"));
        stubQuotes(ClassificationMarket.JAPAN, Map.of(december, quotes, opening, quotes), opening);
        when(quoteService.findPreviousTradingDay(any(), any())).thenReturn(LocalDate.of(2027, 1, 4));

        assertThat(readMonth(ClassificationMarket.JAPAN, opening)).isEqualTo("2026-12");

        stubQuotes(ClassificationMarket.JAPAN, Map.of(december, quotes, opening, quotes, closing, quotes), closing);
        assertThat(readMonth(ClassificationMarket.JAPAN, closing)).isEqualTo("2027-01");
    }

    @Test
    void 미국_월간은_애프터마켓이_아니라_16시_종가_줄로_계산한다() {
        LocalDateTime close = LocalDateTime.of(2026, 12, 30, 16, 0);
        LocalDateTime afterHours = LocalDateTime.of(2026, 12, 30, 20, 0);
        stubQuotes(
                ClassificationMarket.USA,
                Map.of(close, List.of(quote("AAPL", "102", "2")), afterHours, List.of(quote("AAPL", "109", "9"))),
                afterHours);

        HomeMarket market = reader.read(ClassificationMarket.USA, SETTINGS, afterHours);

        assertThat(market.monthLeader().changeRate()).isEqualByComparingTo("2");
        assertThat(market.groups().getFirst().changeRate()).isEqualByComparingTo("9");
    }

    @Test
    void 미국_프리마켓에는_지수를_비운다() {
        LocalDateTime premarket = LocalDateTime.of(2026, 12, 30, 9, 25);
        stubQuotes(ClassificationMarket.USA, Map.of(premarket, List.of(quote("AAPL", "102", "2"))), premarket);

        assertThat(readIndexRate(ClassificationMarket.USA, premarket)).isNull();
    }

    @Test
    void 지수는_같은_시각의_장중_값을_쓰고_대만_마감_칸만_거래소_종가를_쓴다() {
        LocalDateTime previous = LocalDateTime.of(2026, 12, 29, 13, 30);
        LocalDateTime close = LocalDateTime.of(2026, 12, 30, 13, 30);
        Map<LocalDateTime, List<Quote>> quotes = Map.of(previous, List.of(), close, List.of());
        when(indexCloseService.findCloses(any(), any(), any()))
                .thenReturn(List.of(
                        new IndexClose(previous.toLocalDate(), new BigDecimal("200")),
                        new IndexClose(close.toLocalDate(), new BigDecimal("202"))));
        when(indexQuoteService.findQuotes(any(), eq(close.toLocalDate())))
                .thenReturn(List.of(new IndexQuote(close, new BigDecimal("0.7"))));

        stubQuotes(ClassificationMarket.TAIWAN, quotes, close);
        assertThat(readIndexRate(ClassificationMarket.TAIWAN, close)).isEqualByComparingTo("1");
        stubQuotes(ClassificationMarket.JAPAN, quotes, close);
        assertThat(readIndexRate(ClassificationMarket.JAPAN, close.plusDays(1))).isEqualByComparingTo("0.7");
    }

    private String readMonth(ClassificationMarket market, LocalDateTime now) {
        return reader.read(market, SETTINGS, now).monthLeader().month();
    }

    private BigDecimal readIndexRate(ClassificationMarket market, LocalDateTime now) {
        return reader.read(market, SETTINGS, now).indexes().getFirst().changeRate();
    }

    private void stubQuotes(
            ClassificationMarket market, Map<LocalDateTime, List<Quote>> quotesByTime, LocalDateTime live) {
        String name = market.name();
        when(quoteService.findSnapshotTimes(name))
                .thenReturn(quotesByTime.keySet().stream().sorted().toList());
        when(quoteService.findQuotes(name, null)).thenReturn(new QuoteSnapshot(live, quotesByTime.get(live)));
        quotesByTime.forEach((time, quotes) ->
                when(quoteService.findQuotes(name, time)).thenReturn(new QuoteSnapshot(time, quotes)));
        when(quoteService.findQuotesByTime(eq(name), anyCollection(), anyCollection()))
                .thenAnswer(invocation -> invocation.<Collection<LocalDateTime>>getArgument(1).stream()
                        .collect(Collectors.toMap(Function.identity(), quotesByTime::get)));
    }

    private static Category category(long id, String name) {
        return new Category(id, null, name, UUID.randomUUID(), null);
    }

    private static Quote quote(String code, String price, String changeRate) {
        return new Quote(
                code,
                new BigDecimal(price),
                new BigDecimal("100"),
                new BigDecimal(changeRate),
                new BigDecimal("1000"),
                true);
    }
}
