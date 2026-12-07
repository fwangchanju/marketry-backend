package kr.co.marketry.domain.stock.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import kr.co.marketry.domain.stock.enums.ExchangeType;

public interface StockDailyPriceRepositoryCustom {
    /** 캘린더 행이 있는 날짜 중 해당 거래소의 일봉이 하나라도 있는 날짜. 날짜마다 존재 여부(EXISTS)만 확인한다. */
    List<LocalDate> findCalendarDatesWithPrice(ExchangeType exchangeType, LocalDate from, LocalDate to);

    /** stockCodes 중 from 이후 해당 거래소 일봉이 하나라도 있는 종목코드. */
    Set<String> findStockCodesTradedSince(ExchangeType exchangeType, LocalDate from, List<String> stockCodes);
}
