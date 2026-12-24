package kr.co.marketry.domain.stock.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuote;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuoteId;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasIndexQuoteRepository;
import org.junit.jupiter.api.Test;

class TaiwanIndexRetentionServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    private final MarketIndexDailyRepository closes = mock(MarketIndexDailyRepository.class);
    private final OverseasIndexQuoteRepository quotes = mock(OverseasIndexQuoteRepository.class);
    private final TaiwanIndexRetentionService service = new TaiwanIndexRetentionService(closes, quotes);

    @Test
    void 최근_거래일보다_앞선_장중_값만_지운다() {
        savedDays(18, 21, 22, 23);
        var older = List.of(OverseasIndexQuote.create(
                new OverseasIndexQuoteId("TAIEX", LocalDate.of(2026, 12, 18).atTime(9, 5)),
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ZERO));
        when(quotes.findByIdMarketAndIdSnapshotTimeLessThan(
                        "TAIEX", LocalDate.of(2026, 12, 21).atStartOfDay()))
                .thenReturn(older);

        service.cleanup(TODAY, 3);

        verify(quotes).deleteAll(older);
    }

    @Test
    void 저장한_거래일이_모자라면_지우지_않는다() {
        savedDays(22, 23);

        service.cleanup(TODAY, 3);

        verifyNoInteractions(quotes);
    }

    private void savedDays(Integer... days) {
        BigDecimal price = BigDecimal.ONE;
        when(closes.findByIdMarketAndIdTradeDateBetweenOrderByIdTradeDateAsc(eq("TAIEX"), any(), any()))
                .thenReturn(Stream.of(days)
                        .map(day -> MarketIndexDaily.create(
                                "TAIEX",
                                LocalDate.of(2026, 12, day),
                                price,
                                price,
                                price,
                                price,
                                0L,
                                null,
                                LocalDateTime.MIN))
                        .toList());
    }
}
