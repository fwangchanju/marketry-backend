package kr.co.marketry.domain.stock.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "bank-of-korea")
public record BankOfKoreaProperties(String apiKey) {
    @Override
    public String toString() {
        return "BankOfKoreaProperties[credentials=redacted]";
    }
}
