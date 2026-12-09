package kr.co.marketry.domain.stock.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.properties.QuoteSourceProperties;
import org.springframework.stereotype.Component;

/** 설정값으로 시장마다 시세 출처 하나를 고른다. 설정에 적힌 출처가 없거나 묶음 크기가 1보다 작으면 앱이 시작하지 않는다. */
@Component
public class QuoteSources {
    private final QuoteSource japan;
    private final QuoteSource usa;
    private final QuoteSource exchangeRate;

    public QuoteSources(List<QuoteSource> sources, QuoteSourceProperties properties) {
        Map<String, QuoteSource> byName = new HashMap<>();
        for (QuoteSource source : sources) {
            if (source.maxBatchSize() < 1) {
                throw new IllegalStateException("시세 출처의 묶음 크기가 1보다 작습니다: " + source.sourceName());
            }
            if (byName.put(source.sourceName(), source) != null) {
                throw new IllegalStateException("같은 이름의 시세 출처가 둘입니다: " + source.sourceName());
            }
        }
        this.japan = pick(byName, "marketry.quote-source.jp", properties.jp());
        this.usa = pick(byName, "marketry.quote-source.us", properties.us());
        this.exchangeRate = pick(byName, "marketry.quote-source.exchange-rate", properties.exchangeRate());
    }

    /** 시험용: 모든 시장에 같은 출처. */
    public static QuoteSources of(QuoteSource source) {
        String name = source.sourceName();
        return new QuoteSources(List.of(source), new QuoteSourceProperties(name, name, name, null));
    }

    public QuoteSource of(Country country) {
        return switch (country) {
            case JP -> japan;
            case US -> usa;
            default -> throw new IllegalArgumentException("시세 출처가 정해지지 않은 시장입니다: " + country);
        };
    }

    public QuoteSource forExchangeRate() {
        return exchangeRate;
    }

    private static QuoteSource pick(Map<String, QuoteSource> byName, String key, String name) {
        QuoteSource source = name == null ? null : byName.get(name);
        if (source == null) {
            throw new IllegalStateException(key + "에 적힌 시세 출처가 없습니다: " + name + " (있는 것: " + byName.keySet() + ")");
        }
        return source;
    }
}
