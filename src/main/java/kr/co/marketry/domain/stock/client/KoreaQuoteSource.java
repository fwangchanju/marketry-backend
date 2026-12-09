package kr.co.marketry.domain.stock.client;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Predicate;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.stock.enums.ExchangeType;

/**
 * 한국(코스피·코스닥) 시세를 주는 출처의 공통 창구. 수집기는 이 창구만 부르고 어느 출처인지 모른다. 출처는 {@link KoreaQuoteSources}가
 * 설정값으로 고른다.
 *
 * <p>새 출처의 연결 코드가 지켜야 할 약속:
 *
 * <ul>
 *   <li>종목 코드는 꼬리 없는 6자리 우리 표기다. 출처 표기를 떼는 일은 연결 코드가 한다.
 *   <li>장 상태 코드는 지금 저장된 번호(키움 번호)를 우리 번호로 쓴다. 다른 출처는 자기 값을 이 번호로 바꿔 넣는다(2026-12-09 결정).
 *   <li>값이 없으면 데이터 없음 오류를 던진다. 호출 실패의 재시도는 수집기가 한다.
 * </ul>
 */
public interface KoreaQuoteSource {

    /** 설정값에 쓰는 출처 이름. */
    String sourceName();

    /** 그 시장의 지금 지수와 상승·하락 종목 수. */
    MarketOverview fetchMarketOverview(Market market);

    /**
     * 그 시장 전 종목의 지금 시세(KRX·NXT 합산). keep이 받아들인 종목만 돌려주고, 하나도 없으면 데이터 없음 오류를 던진다. snapshotTime은 오류
     * 문구에만 쓴다.
     */
    List<StockPrice> fetchMarketPrices(Market market, LocalDateTime snapshotTime, Predicate<String> keep);

    record MarketOverview(
            BigDecimal indexValue,
            BigDecimal changeValue,
            BigDecimal changeRate,
            BigDecimal tradeValue,
            String statusCode,
            int risingCount,
            int fallingCount,
            int unchangedCount,
            int upperLimitCount,
            int lowerLimitCount) {}

    record StockPrice(
            String stockCode,
            ExchangeType exchangeType,
            String stockName,
            BigDecimal currentPrice,
            BigDecimal changeValue,
            BigDecimal changeRate) {}
}
