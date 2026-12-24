package kr.co.marketry.domain.stock.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.entity.StockDailyPrice;
import kr.co.marketry.domain.stock.enums.ExchangeType;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class StockPriceDatabaseTest extends DatabaseTest {

    private static final LocalDate DAY = LocalDate.of(2026, 3, 2);

    @Autowired
    private StockDailyPriceRepository stockDailyPriceRepository;

    @Autowired
    private OverseasStockQuoteRepository overseasStockQuoteRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void 기준가가_전날_종가와_다른_날만_분할로_찾는다() {
        // 5대 1 분할: 전날 1000원, 분할 뒤 기준가 200원에서 10원 올랐다.
        saveDaily("split", DAY, "1000", "0");
        saveDaily("split", DAY.plusDays(1), "210", "10");
        saveDaily("split", DAY.plusDays(2), "220", "10");
        saveDaily("plain", DAY, "1000", "0");
        saveDaily("plain", DAY.plusDays(1), "1100", "100");
        // 하루가 빠진 종목은 기준가가 달라도 가격 제한폭으로 설명되면 분할이 아니다.
        saveDaily("gap", DAY, "1000", "0");
        saveDaily("gap", DAY.plusDays(2), "1210", "110");

        var adjustments = stockDailyPriceRepository.findPriceAdjustments();

        assertThat(adjustments).hasSize(1);
        assertThat(adjustments.getFirst().getStockCode()).isEqualTo("split");
        assertThat(adjustments.getFirst().getTradeDate()).isEqualTo(DAY.plusDays(1));
        assertThat(adjustments.getFirst().getFactor()).isEqualByComparingTo("0.2");
    }

    @Test
    void 하루_시세를_정리하면_남길_시각과_다른_시장_다른_날은_남는다() {
        LocalDateTime close = DAY.atTime(16, 0);
        for (String market : List.of("T-US", "T-JP")) {
            saveQuote(market, DAY.atTime(10, 0));
            saveQuote(market, close);
            saveQuote(market, DAY.atTime(19, 0));
            saveQuote(market, DAY.plusDays(1).atTime(10, 0));
        }

        // 미국은 지정한 종가 시각만, 일본은 마지막 시각만 남긴다.
        transactionTemplate.executeWithoutResult(status -> {
            assertThat(overseasStockQuoteRepository.deleteDayExcept(
                            "T-US", DAY.atStartOfDay(), DAY.plusDays(1).atStartOfDay(), close))
                    .isEqualTo(2);
            assertThat(overseasStockQuoteRepository.deleteDayExceptLast(
                            "T-JP", DAY.atStartOfDay(), DAY.plusDays(1).atStartOfDay(), DAY.atTime(19, 0)))
                    .isEqualTo(2);
        });

        assertThat(timesOf("T-US"))
                .containsExactlyInAnyOrder(close, DAY.plusDays(1).atTime(10, 0));
        assertThat(timesOf("T-JP"))
                .containsExactlyInAnyOrder(DAY.atTime(19, 0), DAY.plusDays(1).atTime(10, 0));
    }

    private void saveDaily(String stockCode, LocalDate date, String close, String change) {
        BigDecimal price = new BigDecimal(close);
        StockDailyPrice daily = StockDailyPrice.create(
                stockCode, ExchangeType.KRX, date, price, price, price, price, 1L, date.atTime(20, 0));
        daily.applyAdjustment(new BigDecimal(change), null, null);
        stockDailyPriceRepository.save(daily);
    }

    private void saveQuote(String market, LocalDateTime time) {
        overseasStockQuoteRepository.save(OverseasStockQuote.create(
                new OverseasStockQuoteId(market, "TEST", time),
                BigDecimal.TEN,
                BigDecimal.TEN,
                BigDecimal.ZERO,
                BigDecimal.TEN));
    }

    private List<LocalDateTime> timesOf(String market) {
        return overseasStockQuoteRepository.findAllByIdMarketAndIdStockCode(market, "TEST").stream()
                .map(quote -> quote.getId().getSnapshotTime())
                .toList();
    }
}
