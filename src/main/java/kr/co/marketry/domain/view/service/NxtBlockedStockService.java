package kr.co.marketry.domain.view.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import kr.co.marketry.domain.stock.entity.StockInfo;
import kr.co.marketry.domain.stock.enums.ExchangeType;
import kr.co.marketry.domain.stock.repository.StockDailyPriceRepository;
import kr.co.marketry.domain.stock.repository.StockInfoRepository;
import kr.co.marketry.domain.view.dto.NxtBlockedStock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NxtBlockedStockService {
    // 키움 투자 유의 구분에서 '해당 없음'을 뜻하는 값.
    private static final String NO_WARNING = "0";
    // 이 기간 안에 NXT 일봉이 있어야 '원래 NXT에서 거래되던 종목'으로 본다. 처음부터 NXT에 없던 유의 종목을 빼기 위한 기준이다.
    private static final int RECENT_NXT_TRADE_DAYS = 10;

    private final StockInfoRepository stockInfoRepository;
    private final StockDailyPriceRepository stockDailyPriceRepository;

    /**
     * 오늘 NXT 거래가 막힌 종목 — 지금 NXT 거래 불가이고, 투자 유의 지정이 있고, 최근 NXT 거래 기록이 있는 종목. 정식으로 NXT에서 빠진
     * 종목은 유의 지정이 없어 들어오지 않는다. 시가총액이 큰 순서다.
     */
    @Transactional(readOnly = true)
    public List<NxtBlockedStock> findBlockedStocks(LocalDate today) {
        List<StockInfo> warned =
                stockInfoRepository.findByActiveTrueAndNxtEnabledFalseAndOrderWarningNotNullAndOrderWarningNot(
                        NO_WARNING);
        if (warned.isEmpty()) {
            return List.of();
        }
        Set<String> recentlyTraded = stockDailyPriceRepository.findStockCodesTradedSince(
                ExchangeType.NXT,
                today.minusDays(RECENT_NXT_TRADE_DAYS),
                warned.stream().map(StockInfo::getStockCode).toList());
        return warned.stream()
                .filter(stock -> recentlyTraded.contains(stock.getStockCode()))
                .sorted(Comparator.comparing(NxtBlockedStockService::marketCapitalizationOf)
                        .reversed())
                .map(stock -> new NxtBlockedStock(stock.getStockCode(), stock.getStockName(), stock.getOrderWarning()))
                .toList();
    }

    private static BigDecimal marketCapitalizationOf(StockInfo stock) {
        if (stock.getLastPrice() == null) {
            return BigDecimal.ZERO;
        }
        return stock.getLastPrice().multiply(BigDecimal.valueOf(stock.getListCount()));
    }
}
