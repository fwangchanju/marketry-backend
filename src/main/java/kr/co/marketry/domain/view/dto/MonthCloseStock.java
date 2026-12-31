package kr.co.marketry.domain.view.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 종목 하나의 날짜별 종가·등락률·기준 시가총액. 값은 그날 지도({@link HeatmapItem})와 같고, 그날 지도에 없는 종목(가격 없음, 연속 5거래일
 * 정지)은 세 값이 모두 null이다.
 */
public record MonthCloseStock(
        String stockCode,
        String stockName,
        List<BigDecimal> currentPrices,
        List<BigDecimal> changeRates,
        List<BigDecimal> totalMarketValues) {}
