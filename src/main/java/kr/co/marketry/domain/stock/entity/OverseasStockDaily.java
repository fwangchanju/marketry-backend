package kr.co.marketry.domain.stock.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.EqualsAndHashCode;
import lombok.Getter;

/** 해외 종목의 날짜별 일봉. 종목 차트의 원본이다. */
@Table(name = "overseas_stock_daily")
@Entity
@Getter
public class OverseasStockDaily {
    @EmbeddedId
    private Id id;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal openPrice;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal highPrice;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal lowPrice;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal closePrice;

    @Column(nullable = false)
    private long volume;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    protected OverseasStockDaily() {}

    public static OverseasStockDaily create(
            String market,
            String stockCode,
            LocalDate tradeDate,
            BigDecimal openPrice,
            BigDecimal highPrice,
            BigDecimal lowPrice,
            BigDecimal closePrice,
            long volume,
            LocalDateTime collectedAt) {
        var entity = new OverseasStockDaily();
        entity.id = new Id(market, stockCode, tradeDate);
        entity.openPrice = openPrice;
        entity.highPrice = highPrice;
        entity.lowPrice = lowPrice;
        entity.closePrice = closePrice;
        entity.volume = volume;
        entity.createdAt = collectedAt;
        return entity;
    }

    /** 감자·분할 등으로 주식 수가 바뀌었을 때 그 앞의 가격과 거래량을 지금 기준으로 고친다. */
    public void adjustPrice(BigDecimal factor) {
        this.openPrice = openPrice.multiply(factor).setScale(2, RoundingMode.HALF_UP);
        this.highPrice = highPrice.multiply(factor).setScale(2, RoundingMode.HALF_UP);
        this.lowPrice = lowPrice.multiply(factor).setScale(2, RoundingMode.HALF_UP);
        this.closePrice = closePrice.multiply(factor).setScale(2, RoundingMode.HALF_UP);
        this.volume = BigDecimal.valueOf(volume)
                .divide(factor, 0, RoundingMode.HALF_UP)
                .longValue();
    }

    @Embeddable
    @Getter
    @EqualsAndHashCode
    public static class Id implements Serializable {
        @Column(nullable = false, length = 16)
        private String market;

        @Column(nullable = false, length = 16)
        private String stockCode;

        @Column(nullable = false)
        private LocalDate tradeDate;

        protected Id() {}

        public Id(String market, String stockCode, LocalDate tradeDate) {
            this.market = market;
            this.stockCode = stockCode;
            this.tradeDate = tradeDate;
        }
    }
}
