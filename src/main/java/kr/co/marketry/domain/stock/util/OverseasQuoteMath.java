package kr.co.marketry.domain.stock.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;

/** 일본·미국·대만 시세가 함께 쓰는 등락률·시가총액 계산. */
public final class OverseasQuoteMath {
    private static final int CHANGE_RATE_SCALE = 2;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);

    private OverseasQuoteMath() {}

    public static BigDecimal changeRateOf(BigDecimal price, BigDecimal previousClose) {
        return price.subtract(previousClose)
                .multiply(PERCENT)
                .divide(previousClose, CHANGE_RATE_SCALE, RoundingMode.HALF_UP);
    }

    /** 기준 시가총액을 기준 가격에서 지금 가격까지의 변화만큼 잇는다. */
    public static BigDecimal marketValueOf(BigDecimal baseMarketValue, BigDecimal basePrice, BigDecimal price) {
        return baseMarketValue.multiply(price).divide(basePrice, 0, RoundingMode.HALF_UP);
    }

    /** 시가총액 날짜의 종가. 그날 봉이 없으면 그 앞의 가장 가까운 봉을 쓰고, 그것도 없으면 첫 봉을 쓴다. */
    public static BigDecimal closeOn(List<DailyBar> bars, LocalDate date) {
        if (bars.isEmpty()) {
            throw new IllegalStateException("일봉이 없습니다");
        }
        BigDecimal close = bars.getFirst().close();
        for (DailyBar bar : bars) {
            if (bar.date().isAfter(date)) {
                break;
            }
            close = bar.close();
        }
        return close;
    }
}
