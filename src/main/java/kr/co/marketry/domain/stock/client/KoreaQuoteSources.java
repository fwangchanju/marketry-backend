package kr.co.marketry.domain.stock.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.co.marketry.domain.stock.properties.QuoteSourceProperties;
import org.springframework.stereotype.Component;

/** 설정값(marketry.quote-source.kr)으로 한국 시세 출처 하나를 고른다. 적힌 출처가 없으면 앱이 시작하지 않는다. */
@Component
public class KoreaQuoteSources {
    private final KoreaQuoteSource korea;

    public KoreaQuoteSources(List<KoreaQuoteSource> sources, QuoteSourceProperties properties) {
        Map<String, KoreaQuoteSource> byName = new HashMap<>();
        for (KoreaQuoteSource source : sources) {
            if (byName.put(source.sourceName(), source) != null) {
                throw new IllegalStateException("같은 이름의 한국 시세 출처가 둘입니다: " + source.sourceName());
            }
        }
        String name = properties.kr();
        KoreaQuoteSource source = name == null ? null : byName.get(name);
        if (source == null) {
            throw new IllegalStateException(
                    "marketry.quote-source.kr에 적힌 시세 출처가 없습니다: " + name + " (있는 것: " + byName.keySet() + ")");
        }
        this.korea = source;
    }

    /** 시험용: 이 출처 하나. */
    public static KoreaQuoteSources of(KoreaQuoteSource source) {
        return new KoreaQuoteSources(
                List.of(source), new QuoteSourceProperties(null, null, null, source.sourceName(), null));
    }

    public KoreaQuoteSource get() {
        return korea;
    }
}
