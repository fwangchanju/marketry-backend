package kr.co.marketry.domain.stock.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 시장마다 쓸 시세 출처 이름. 출처를 바꿀 때는 이 값만 바꾼다(그 출처의 연결 코드가 있어야 한다). */
@ConfigurationProperties(prefix = "marketry.quote-source")
public record QuoteSourceProperties(String jp, String us, String exchangeRate, String kr, String twIndex) {}
