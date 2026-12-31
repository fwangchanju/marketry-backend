package kr.co.marketry.domain.view.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 종목 차트의 일봉 한 칸. 분할·병합·감자 앞의 가격과 거래량은 지금 기준으로 맞춘 값(수정주가)이다.
 *
 * <p>provisional이 true면 아직 확정되지 않은 날(장중)의 임시 봉이다. 한국은 5분 시세의 첫 값·최고·최저·마지막 값으로 만들어 실제
 * 시가·고가·저가와 다를 수 있고 거래량은 0이다. 일본은 장중에 받은 야후 일봉(실제 시가·고가·저가·그때까지 거래량)이다.
 *
 * <p>awaitingOpen이 true면 미국 프리마켓 동안 오늘 자리에 두는 칸이다. 시가·고가·저가·종가가 모두 앞 봉의 종가이고, 화면은 봉 대신
 * 가로선으로 그린다(2027-01-01 사용자 결정).
 */
public record StockDailyCandle(
        LocalDate date,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        long volume,
        boolean provisional,
        boolean awaitingOpen) {

    public StockDailyCandle(
            LocalDate date, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, long volume) {
        this(date, open, high, low, close, volume, false);
    }

    public StockDailyCandle(
            LocalDate date,
            BigDecimal open,
            BigDecimal high,
            BigDecimal low,
            BigDecimal close,
            long volume,
            boolean provisional) {
        this(date, open, high, low, close, volume, provisional, false);
    }
}
