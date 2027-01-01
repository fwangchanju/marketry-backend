package kr.co.marketry.domain.stock.collector;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.Map;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;

/** 일본·미국 장중 시세의 전일 종가 줄 찾기. */
final class PreviousCloseRows {
    // 전일 종가 줄을 찾을 때 거슬러 볼 날 수. 주말·연휴를 건너도 마지막 거래일이 들어오게 넉넉히 본다.
    private static final int LOOKBACK_DAYS = 10;

    private PreviousCloseRows() {}

    /** 이 날짜 앞에서 종가가 저장된 가장 최근 날의 종목별 종가 줄. 없으면 빈 값이다. */
    static Map<String, OverseasStockQuote> find(
            OverseasStockQuoteRepository repository, String market, LocalDate date, LocalTime closeTime) {
        Map<String, OverseasStockQuote> rows = new HashMap<>();
        for (int back = 1; back <= LOOKBACK_DAYS && rows.isEmpty(); back++) {
            for (OverseasStockQuote quote : repository.findAllByIdMarketAndIdSnapshotTime(
                    market, date.minusDays(back).atTime(closeTime))) {
                rows.put(quote.getId().getStockCode(), quote);
            }
        }
        return rows;
    }
}
