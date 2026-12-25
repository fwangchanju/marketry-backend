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
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;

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

    /**
     * 새로 넣은 종목의 마지막 종가를 그 시장의 가장 최근 시각에 넣을 줄. 화면은 최근 시각 한 칸을 그리고 일본 5분 수집은 그 칸의 종목만 이어 받아서,
     * 종가 줄(일본 15:30)만 있으면 그 뒤 칸(15:35, 미국 애프터마켓)이 최근인 동안 새 종목이 보이지도 이어지지도 않는다. 종가와 날짜가 다르면 아직
     * 그날 시세를 받지 못한 것이라 변동 없음으로 둔다.
     */
    static OverseasStockQuote atLatestSnapshot(OverseasStockQuote lastClose, LocalDateTime latestSnapshotTime) {
        boolean isSameDay = lastClose.getId().getSnapshotTime().toLocalDate().equals(latestSnapshotTime.toLocalDate());
        return OverseasStockQuote.create(
                new OverseasStockQuoteId(
                        lastClose.getId().getMarket(), lastClose.getId().getStockCode(), latestSnapshotTime),
                lastClose.getCurrentPrice(),
                isSameDay ? lastClose.getLastPrice() : lastClose.getCurrentPrice(),
                isSameDay ? lastClose.getChangeRate() : BigDecimal.ZERO,
                lastClose.getTotalMarketValue());
    }

    /** 최근 시각 칸에 아직 없는 종목이면 마지막 종가를 그 칸에도 넣는다. */
    static void saveAtLatestSnapshot(OverseasStockQuoteRepository quotes, List<OverseasStockQuote> rows) {
        if (rows.isEmpty()) {
            return;
        }
        OverseasStockQuote lastClose = rows.getLast();
        quotes.findFirstByIdMarketOrderByIdSnapshotTimeDesc(lastClose.getId().getMarket())
                .map(latest -> latest.getId().getSnapshotTime())
                .filter(latestTime -> latestTime.isAfter(lastClose.getId().getSnapshotTime()))
                .map(latestTime -> atLatestSnapshot(lastClose, latestTime))
                .filter(row -> quotes.existsById(row.getId()) == false)
                .ifPresent(quotes::save);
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
