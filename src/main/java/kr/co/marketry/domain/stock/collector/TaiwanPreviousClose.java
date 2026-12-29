package kr.co.marketry.domain.stock.collector;

import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 대만 장중 등락률의 기준이 되는 전 거래일 종가. 지수와 종목이 함께 쓴다. */
@Component
@RequiredArgsConstructor
public class TaiwanPreviousClose {
    private static final int LOOKBACK_DAYS = 40;

    private final QuoteSources sources;
    private final MarketIndexDailyRepository closes;

    /** 전 거래일의 지수 종가 줄. 그날 종가를 아직 저장하지 못했으면 이틀 치가 하루 등락률로 보이므로 예외를 던진다. */
    public MarketIndexDaily of(LocalDate day) {
        LocalDate from = day.minusDays(LOOKBACK_DAYS);
        LocalDate until = day.minusDays(1);
        List<MarketIndexDaily> saved = closes.findByIdMarketAndIdTradeDateBetweenOrderByIdTradeDateAsc(
                TaiwanIndexCollector.INDEX_MARKET, from, until);
        if (saved.isEmpty()) {
            throw new IllegalStateException("대만 지수의 전 거래일 종가가 없습니다");
        }
        MarketIndexDaily last = saved.getLast();
        LocalDate lastSavedDay = last.getId().getTradeDate();
        // 마지막 저장일 하루만 물으면 야후가 그날 종가를 비워 둔 날에 응답이 통째로 비어 실패한다(2026-12-29에 12/28 종가가 비었다). 넉넉한 기간으로 묻는다.
        boolean missed = sources.forTaiwanIntraday().fetchDailyBars(Instrument.index(Country.TW), from, until).stream()
                .anyMatch(bar -> bar.date().isAfter(lastSavedDay) && bar.date().isBefore(day));
        if (missed) {
            throw new IllegalStateException("대만 지수의 전 거래일 종가가 아직 저장되지 않았습니다. 마지막 종가: " + lastSavedDay);
        }
        return last;
    }
}
