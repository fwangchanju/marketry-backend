package kr.co.marketry.domain.stock.service;

import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuote;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasIndexQuoteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 대만 지수의 장중 값은 최근 거래일 몇 개만 둔다. 종가는 일봉 표에 따로 있어 그 앞 날짜는 모두 지운다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaiwanIndexRetentionService {
    private static final String INDEX_MARKET = "TAIEX";
    // 춘절처럼 길게 쉬어도 거래일 5개가 들어오는 기간.
    private static final int LOOKBACK_DAYS = 40;

    private final MarketIndexDailyRepository closes;
    private final OverseasIndexQuoteRepository quotes;

    @Transactional
    public void cleanup(LocalDate today, int retainedTradingDays) {
        List<MarketIndexDaily> days = closes.findByIdMarketAndIdTradeDateBetweenOrderByIdTradeDateAsc(
                INDEX_MARKET, today.minusDays(LOOKBACK_DAYS), today);
        if (days.size() < retainedTradingDays) {
            return;
        }
        LocalDate oldestKept =
                days.get(days.size() - retainedTradingDays).getId().getTradeDate();
        List<OverseasIndexQuote> older =
                quotes.findByIdMarketAndIdSnapshotTimeLessThan(INDEX_MARKET, oldestKept.atStartOfDay());
        if (older.isEmpty()) {
            return;
        }
        quotes.deleteAll(older);
        log.info("[대만지수정리] 삭제완료 | context : {}|{}", oldestKept, older.size());
    }
}
