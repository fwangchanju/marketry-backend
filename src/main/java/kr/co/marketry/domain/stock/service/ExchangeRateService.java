package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSources;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 해외 시장 화폐의 원화 환율(1단위 당 원). STOCK 표의 원화 시가총액과 여러 나라를 모은 지도의 박스 크기에 쓴다.
 *
 * <p>일본 시세처럼 야후에서 받는다. 저장하지 않고 메모리에만 두며, 받지 못하면 마지막으로 받은 값을 그대로 둔다. 한 번도 받지 못한 시장은
 * 결과에서 빠지고 화면이 자기 고정값을 쓴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExchangeRateService {

    // 시장 이름(화면 API 키) → 환율 대상. 값은 그 화폐 1단위 당 원이다(엔은 1엔 당 원).
    private static final Map<String, Instrument> RATE_BY_MARKET = Map.of(
            "USA", Instrument.exchangeRate(Country.US),
            "JAPAN", Instrument.exchangeRate(Country.JP),
            "TAIWAN", Instrument.exchangeRate(Country.TW));

    private final QuoteSources sources;
    private final Map<String, ExchangeRate> rateByMarket = new ConcurrentHashMap<>();

    /** 모든 시장의 환율을 다시 받는다. 한 시장이 실패해도 다른 시장은 받는다. */
    public void refresh() {
        RATE_BY_MARKET.forEach(this::refreshSafely);
    }

    public Map<String, ExchangeRate> findRates() {
        return Map.copyOf(rateByMarket);
    }

    private void refreshSafely(String market, Instrument rate) {
        try {
            QuoteSource.Quote quote = sources.forExchangeRate().fetchQuote(rate);
            rateByMarket.put(market, new ExchangeRate(quote.currentPrice(), quote.marketTime()));
        } catch (Exception e) {
            log.warn("[환율] 받기 실패, 이전 값 유지 | context : {}|{}", market, rate.code(), e);
        }
    }

    public record ExchangeRate(BigDecimal krwRate, Instant rateTime) {}
}
