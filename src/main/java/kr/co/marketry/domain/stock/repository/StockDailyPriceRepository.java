package kr.co.marketry.domain.stock.repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import kr.co.marketry.domain.stock.dto.DailyClosePrice;
import kr.co.marketry.domain.stock.entity.StockDailyPrice;
import kr.co.marketry.domain.stock.enums.ExchangeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockDailyPriceRepository
        extends JpaRepository<StockDailyPrice, Long>, StockDailyPriceRepositoryCustom {
    List<StockDailyPrice> findByStockCodeAndExchangeTypeAndTradeDateBetween(
            String stockCode, ExchangeType exchangeType, LocalDate startDate, LocalDate endDate);

    List<StockDailyPrice> findByStockCodeAndExchangeTypeAndTradeDateGreaterThanEqualOrderByTradeDateAsc(
            String stockCode, ExchangeType exchangeType, LocalDate startDate);

    @Query("select max(p.tradeDate) from StockDailyPrice p where p.exchangeType = :exchange and p.tradeDate < :date")
    Optional<LocalDate> findLatestTradeDateBefore(
            @Param("exchange") ExchangeType exchange, @Param("date") LocalDate date);

    /** 전일 대비로 구한 그날의 기준가(종가 − 전일 대비). 분할일에는 분할을 반영한 값이다. */
    @Query("select new kr.co.marketry.domain.stock.dto.DailyClosePrice(p.stockCode, p.closePrice - p.changeValue)"
            + " from StockDailyPrice p where p.exchangeType = :exchange and p.tradeDate = :date"
            + " and p.changeValue is not null and p.closePrice > 0")
    List<DailyClosePrice> findBasePrices(@Param("exchange") ExchangeType exchange, @Param("date") LocalDate date);

    /**
     * 기준가가 전날 종가와 다른 날(분할·병합·감자 등)과 그 비율. KRX 전체를 한 번 훑으므로 결과를 캐시해서 쓴다.
     *
     * <p>바로 앞 거래일 일봉이 빠진 종목은 기준가가 저장된 앞 종가와 다른 것이 당연해 분할로 보지 않는다(2026-11-18·12-10 일봉 누락 때 보통
     * 종목 약 2천 개씩이 분할로 잡혔다). 이때는 키움이 준 수정 비율이 있거나, 빠진 날의 가격 제한폭(30%)으로 설명되지 않는 차이만 분할로 본다.
     *
     * <p>키움이 전일 대비에 분할을 반영하지 않은 날(2023-01-27 138360)은 시가가 수정 비율만큼 실제로 움직였을 때만 그 비율을 쓴다.
     */
    @Query(value = """
                    WITH calendar AS (
                        SELECT trade_date, row_number() OVER (ORDER BY trade_date) AS day_no
                        FROM (SELECT DISTINCT trade_date FROM stock_daily_price WHERE exchange_type = 'KRX') days
                    ), daily AS (
                        SELECT p.stock_code, p.trade_date, p.adjust_rate, p.open_price, p.close_price - p.change_value AS base,
                               lag(p.close_price) OVER w AS previous,
                               c.day_no - lag(c.day_no) OVER w AS gap
                        FROM stock_daily_price p JOIN calendar c ON c.trade_date = p.trade_date
                        WHERE p.exchange_type = 'KRX' AND p.close_price > 0
                        WINDOW w AS (PARTITION BY p.stock_code ORDER BY p.trade_date)
                    )
                    SELECT stock_code AS stockCode, trade_date AS tradeDate,
                           CASE WHEN (gap > 1 OR abs(base - previous) <= 1) AND adjust_rate <> 0 AND adjust_rate > -100
                                THEN 1 + adjust_rate / 100
                                ELSE base / previous END AS factor
                    FROM daily
                    WHERE previous > 0 AND base > 0
                      AND (abs(base - previous) > 1
                           OR (abs(adjust_rate) > 31 AND adjust_rate > -100
                               AND open_price / previous / (1 + adjust_rate / 100) BETWEEN 0.69 AND 1.31
                               AND open_price / previous NOT BETWEEN 0.69 AND 1.31))
                      AND (gap = 1 OR (adjust_rate <> 0 AND adjust_rate > -100)
                           OR base / previous < power(0.69, gap - 1) OR base / previous > power(1.31, gap - 1))
                    ORDER BY stock_code, trade_date
                    """, nativeQuery = true)
    List<PriceAdjustmentRow> findPriceAdjustments();

    interface PriceAdjustmentRow {
        String getStockCode();

        LocalDate getTradeDate();

        BigDecimal getFactor();
    }

    long countByExchangeTypeAndTradeDate(ExchangeType exchangeType, LocalDate tradeDate);

    boolean existsByExchangeTypeAndTradeDate(ExchangeType exchangeType, LocalDate tradeDate);

    /** 종목코드와 종가 열만 읽는다. 날짜·거래소 조건은 (trade_date, exchange_type) 인덱스를 탄다. */
    List<DailyClosePrice> findByExchangeTypeAndTradeDate(ExchangeType exchangeType, LocalDate tradeDate);
}
