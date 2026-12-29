package kr.co.marketry.domain.stock.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import lombok.Getter;

@Entity
@Table(name = "overseas_stock_quote")
@Getter
public class OverseasStockQuote {
    @EmbeddedId
    private OverseasStockQuoteId id;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal currentPrice;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal lastPrice;

    @Column(nullable = false, precision = 8, scale = 2)
    private BigDecimal changeRate;

    @Column(nullable = false, precision = 20, scale = 0)
    private BigDecimal totalMarketValue;

    @Column(name = "close_verified")
    private Boolean closeVerified;

    protected OverseasStockQuote() {}

    public void changeMarketValue(BigDecimal totalMarketValue) {
        this.totalMarketValue = totalMarketValue;
    }

    /** 감자·분할 등으로 주식 수가 바뀌었을 때 그 앞의 가격을 지금 기준으로 고친다. 등락률은 그대로다. */
    public void adjustPrice(BigDecimal factor, boolean adjustMarketValue) {
        this.currentPrice = currentPrice.multiply(factor).setScale(2, RoundingMode.HALF_UP);
        this.lastPrice = lastPrice.multiply(factor).setScale(2, RoundingMode.HALF_UP);
        if (adjustMarketValue) {
            this.totalMarketValue = totalMarketValue.multiply(factor).setScale(0, RoundingMode.HALF_UP);
        }
    }

    /** 전일 종가를 바꾸고 등락률을 다시 계산한다. */
    public void changeLastPrice(BigDecimal lastPrice) {
        this.lastPrice = lastPrice;
        this.changeRate = currentPrice
                .subtract(lastPrice)
                .multiply(BigDecimal.valueOf(100))
                .divide(lastPrice, 2, RoundingMode.HALF_UP);
    }

    public void markCloseVerified() {
        this.closeVerified = true;
    }

    public static OverseasStockQuote create(
            OverseasStockQuoteId id,
            BigDecimal currentPrice,
            BigDecimal lastPrice,
            BigDecimal changeRate,
            BigDecimal totalMarketValue) {
        OverseasStockQuote quote = new OverseasStockQuote();
        quote.id = id;
        quote.currentPrice = currentPrice;
        quote.lastPrice = lastPrice;
        quote.changeRate = changeRate;
        quote.totalMarketValue = totalMarketValue;
        return quote;
    }
}
