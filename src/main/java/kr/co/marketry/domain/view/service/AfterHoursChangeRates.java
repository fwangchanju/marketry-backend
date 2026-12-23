package kr.co.marketry.domain.view.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;
import kr.co.marketry.domain.stock.service.ClosingPrices;
import kr.co.marketry.domain.stock.service.SectorPriceCacheService.CachedStockPrice;

/** 시간외 등락률(그날 정규장 종가 대비) 계산 — 시각·DB와 무관한 순수 함수만 모았다. */
final class AfterHoursChangeRates {

    // DB(change_rate)와 같은 소수 자릿수.
    private static final int RATE_SCALE = 4;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private AfterHoursChangeRates() {}

    /**
     * 종목별 등락률을 {@code (현재가 − 종가) ÷ 종가 × 100}으로 바꾼다. 종가가 없는 종목(15:35에는 없다가 이후에
     * 나타난 종목 등)은 결과에서 뺀다 — 0으로 채우면 "안 움직였다"와 "값이 없다"가 구분되지 않는다. 종가가 0이어도
     * 뺀다(나눌 수 없다). 기준이 되는 가격을 보여 줄 수 있게 결과의 전일 종가 자리에는 그 종가를 넣는다.
     */
    static Map<String, CachedStockPrice> apply(Map<String, CachedStockPrice> priceByStockCode, ClosingPrices closing) {
        Map<String, CachedStockPrice> result = new HashMap<>();
        priceByStockCode.forEach((stockCode, price) -> {
            BigDecimal base = closing.priceByStockCode().get(stockCode);
            if (base == null || base.signum() == 0) {
                return;
            }
            BigDecimal rate = price.currentPrice()
                    .subtract(base)
                    .multiply(HUNDRED)
                    .divide(base, RATE_SCALE, RoundingMode.HALF_UP);
            result.put(stockCode, new CachedStockPrice(price.currentPrice(), rate, price.snapshotTime(), base));
        });
        return result;
    }
}
