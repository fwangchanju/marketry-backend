package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 일본·미국 종목이 분할·병합되면 이미 저장한 그 앞의 가격을 지금 기준으로 고친다(2026-12-16). 야후는 분할 뒤 과거 일봉 전체를 새 기준으로
 * 바꿔 주지만 우리는 하루치씩 쌓아 두므로, 그대로 두면 분할일에 가격이 끊긴다(2026-11-20 SNDK 8대 1).
 *
 * <p>분할 여부는 최근 일봉의 저장 종가와 야후 종가를 비교해 정한다. 앞쪽 날짜들만 같은 비율로 어긋나면 분할이다. 고친 뒤에는 두 값이 같아지므로
 * 여러 번 불러도 두 번 고치지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OverseasSplitAdjuster {
    /** 확인할 일봉 범위. */
    public static final int LOOKBACK_DAYS = 14;

    private static final int MIN_EVIDENCE_DAYS = 2;
    private static final BigDecimal SAME_PRICE_TOLERANCE = new BigDecimal("0.01");
    private static final BigDecimal SAME_RATIO_TOLERANCE = new BigDecimal("0.005");
    private static final BigDecimal JUMP_MIN = new BigDecimal("0.7");
    private static final BigDecimal JUMP_MAX = new BigDecimal("1.4");

    private final OverseasStockQuoteRepository quotes;
    private final OverseasStockDailyRepository dailies;

    /** 전일 종가와 지금 가격이 분할을 의심할 만큼 벌어졌는지. 실제 급등락일 수도 있어 일봉 비교로 다시 확인한다. */
    public static boolean isJump(BigDecimal previousClose, BigDecimal price) {
        if (previousClose == null || price == null || previousClose.signum() <= 0) {
            return false;
        }
        BigDecimal ratio = price.divide(previousClose, MathContext.DECIMAL64);
        return ratio.compareTo(JUMP_MIN) < 0 || ratio.compareTo(JUMP_MAX) > 0;
    }

    /**
     * 분할이면 분할일 앞의 시세와 일봉을 모두 고치고 true를 돌려준다. 시가총액은 분할로 바뀌지 않으므로 그대로 둔다.
     *
     * @param date 이 날짜 앞의 저장값만 고친다
     */
    @Transactional
    public boolean adjustPast(String market, String stockCode, LocalDate date, List<DailyBar> bars) {
        Map<LocalDate, BigDecimal> sourceCloses = new HashMap<>();
        bars.forEach(bar -> sourceCloses.put(bar.date(), bar.close()));
        List<OverseasStockDaily> recent =
                dailies.findByIdMarketAndIdStockCodeAndIdTradeDateGreaterThanEqualOrderByIdTradeDateAsc(
                        market, stockCode, date.minusDays(LOOKBACK_DAYS));
        List<BigDecimal> ratios = new ArrayList<>();
        LocalDate splitDate = date;
        for (OverseasStockDaily daily : recent) {
            LocalDate day = daily.getId().getTradeDate();
            BigDecimal sourceClose = sourceCloses.get(day);
            if (day.isBefore(date) == false
                    || sourceClose == null
                    || daily.getClosePrice().signum() <= 0) {
                continue;
            }
            BigDecimal ratio = sourceClose.divide(daily.getClosePrice(), MathContext.DECIMAL64);
            boolean same = ratio.subtract(BigDecimal.ONE).abs().compareTo(SAME_PRICE_TOLERANCE) <= 0;
            if (same && splitDate.equals(date)) {
                splitDate = day;
            } else if (same == false && splitDate.equals(date) == false) {
                // 맞는 날 뒤에 다시 어긋나면 분할이 아니라 하루치 값이 다른 것이다.
                return false;
            }
            if (same == false) {
                ratios.add(ratio);
            }
        }
        if (ratios.size() < MIN_EVIDENCE_DAYS) {
            return false;
        }
        BigDecimal factor = ratios.getLast();
        for (BigDecimal ratio : ratios) {
            if (ratio.divide(factor, MathContext.DECIMAL64)
                            .subtract(BigDecimal.ONE)
                            .abs()
                            .compareTo(SAME_RATIO_TOLERANCE)
                    > 0) {
                return false;
            }
        }
        LocalDate firstUnchanged = splitDate;
        quotes.findAllByIdMarketAndIdStockCode(market, stockCode).stream()
                .filter(quote -> quote.getId().getSnapshotTime().toLocalDate().isBefore(firstUnchanged))
                .forEach(quote -> quote.adjustPrice(factor, false));
        dailies.findAllByIdMarketAndIdStockCode(market, stockCode).stream()
                .filter(daily -> daily.getId().getTradeDate().isBefore(firstUnchanged))
                .forEach(daily -> daily.adjustPrice(factor));
        log.info("[해외 분할 보정] {} {} {} 앞의 가격을 고쳤습니다 | context : {}", market, stockCode, firstUnchanged, factor);
        return true;
    }
}
