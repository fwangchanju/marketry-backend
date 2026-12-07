package kr.co.marketry.domain.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.stock.entity.StockInfo;
import kr.co.marketry.domain.stock.enums.ExchangeType;
import kr.co.marketry.domain.stock.repository.StockDailyPriceRepository;
import kr.co.marketry.domain.stock.repository.StockInfoRepository;
import kr.co.marketry.domain.view.dto.NxtBlockedStock;
import org.junit.jupiter.api.Test;

class NxtBlockedStockServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);
    private final StockInfoRepository stockInfoRepository = mock(StockInfoRepository.class);
    private final StockDailyPriceRepository dailyPriceRepository = mock(StockDailyPriceRepository.class);
    private final NxtBlockedStockService service =
            new NxtBlockedStockService(stockInfoRepository, dailyPriceRepository);

    @Test
    void 최근_NXT_거래_기록이_있는_유의_종목만_시가총액_큰_순서로_준다() {
        StockInfo small = stock("053800", "안랩", 10_000, "5");
        StockInfo large = stock("056360", "코위버", 50_000, "3");
        StockInfo neverNxt = stock("078590", "휴림에이텍", 90_000, "5");
        when(stockInfoRepository.findByActiveTrueAndNxtEnabledFalseAndOrderWarningNotNullAndOrderWarningNot("0"))
                .thenReturn(List.of(small, large, neverNxt));
        when(dailyPriceRepository.findStockCodesTradedSince(
                        ExchangeType.NXT, LocalDate.of(2026, 11, 28), List.of("053800", "056360", "078590")))
                .thenReturn(Set.of("053800", "056360"));

        List<NxtBlockedStock> result = service.findBlockedStocks(TODAY);

        assertThat(result)
                .containsExactly(new NxtBlockedStock("056360", "코위버", "3"), new NxtBlockedStock("053800", "안랩", "5"));
    }

    @Test
    void 유의_종목이_없으면_일봉을_조회하지_않고_빈_목록을_준다() {
        when(stockInfoRepository.findByActiveTrueAndNxtEnabledFalseAndOrderWarningNotNullAndOrderWarningNot("0"))
                .thenReturn(List.of());

        assertThat(service.findBlockedStocks(TODAY)).isEmpty();
        verifyNoInteractions(dailyPriceRepository);
    }

    @Test
    void 현재가가_없는_종목은_맨_뒤로_간다() {
        StockInfo noPrice = stock("001527", "동양2우B", null, "2");
        StockInfo priced = stock("053800", "안랩", 1, "5");
        when(stockInfoRepository.findByActiveTrueAndNxtEnabledFalseAndOrderWarningNotNullAndOrderWarningNot("0"))
                .thenReturn(List.of(noPrice, priced));
        when(dailyPriceRepository.findStockCodesTradedSince(
                        org.mockito.ArgumentMatchers.eq(ExchangeType.NXT),
                        org.mockito.ArgumentMatchers.any(),
                        anyList()))
                .thenReturn(Set.of("001527", "053800"));

        assertThat(service.findBlockedStocks(TODAY))
                .extracting(NxtBlockedStock::stockCode)
                .containsExactly("053800", "001527");
    }

    private static StockInfo stock(String code, String name, Integer price, String orderWarning) {
        StockInfo stock = StockInfo.create(
                code, name, Market.KOSDAQ, "10", null, 1_000L, price == null ? null : BigDecimal.valueOf(price), false);
        stock.updateOrderWarning(orderWarning);
        return stock;
    }
}
