package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;

/** 야후 일봉을 저장할 줄로 바꾸는 계산. 일본과 미국의 과거 데이터 받기가 같이 쓴다. */
final class OverseasBackfillRows {
    private static final int PRICE_SCALE = 2;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);

    private OverseasBackfillRows() {}

    static List<MarketIndexDaily> toIndexDailies(String indexMarket, List<DailyBar> bars, LocalDateTime collectedAt) {
        return bars.stream()
                .map(bar -> MarketIndexDaily.create(
                        indexMarket,
                        bar.date(),
                        price(bar.open()),
                        price(bar.high()),
                        price(bar.low()),
                        price(bar.close()),
                        bar.volume(),
                        null,
                        collectedAt))
                .toList();
    }

    /** 종목 차트용 일봉. 시작일 앞의 봉은 전일 종가를 위해서만 받은 것이라 저장하지 않는다. */
    static List<OverseasStockDaily> toDailies(
            String market, String stockCode, List<DailyBar> bars, LocalDate from, LocalDateTime collectedAt) {
        return bars.stream()
                .filter(bar -> bar.date().isBefore(from) == false)
                .map(bar -> OverseasStockDaily.create(
                        market,
                        stockCode,
                        bar.date(),
                        price(bar.open()),
                        price(bar.high()),
                        price(bar.low()),
                        price(bar.close()),
                        bar.volume(),
                        collectedAt))
                .toList();
    }

    /** 시작일 앞의 값은 전일 종가로만 쓴다. 전일 종가가 없는 첫날(상장일)은 등락률을 알 수 없어 저장하지 않는다. */
    static List<OverseasStockQuote> toQuotes(
            String market,
            LocalTime closeTime,
            String stockCode,
            List<DailyBar> bars,
            BigDecimal latestValue,
            BigDecimal baseClose,
            LocalDate from) {
        List<OverseasStockQuote> rows = new ArrayList<>();
        for (int index = 1; index < bars.size(); index++) {
            DailyBar bar = bars.get(index);
            if (bar.date().isBefore(from)) {
                continue;
            }
            BigDecimal close = price(bar.close());
            BigDecimal previous = price(bars.get(index - 1).close());
            rows.add(OverseasStockQuote.create(
                    new OverseasStockQuoteId(market, stockCode, bar.date().atTime(closeTime)),
                    close,
                    previous,
                    close.subtract(previous).multiply(PERCENT).divide(previous, PRICE_SCALE, RoundingMode.HALF_UP),
                    marketValueOf(latestValue, baseClose, close)));
        }
        return rows;
    }

    /** 시가총액 날짜의 종가. 그날 봉이 없으면 그 앞의 가장 가까운 봉을 쓰고, 그것도 없으면 첫 봉을 쓴다. */
    static BigDecimal closeOn(List<DailyBar> bars, LocalDate date) {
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

    static BigDecimal marketValueOf(BigDecimal latestValue, BigDecimal baseClose, BigDecimal price) {
        return latestValue.multiply(price).divide(baseClose, 0, RoundingMode.HALF_UP);
    }

    private static BigDecimal price(BigDecimal value) {
        return value.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
    }
}
