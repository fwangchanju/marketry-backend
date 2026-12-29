package kr.co.marketry.domain.stock.client;

import java.math.BigDecimal;
import kr.co.marketry.common.enums.Country;

/**
 * 시세를 받을 대상. 출처와 상관없는 우리 표기다. 출처의 표기(예: 도쿄 종목 접미사, 지수 기호)로 바꾸는 일은 각 출처의 연결 코드가 한다.
 *
 * <p>종목의 code는 우리 DB에 저장된 종목 코드 그대로다(일본 4자리, 미국 BRK-B 형식). 지수는 시장마다 대표 지수 하나이고 code는
 * {@link #index}가 정한다. 환율은 그 나라 통화를 원화로 바꾼 값이다.
 *
 * <p>sharesPerUnit은 거래되는 1주가 본국 주식 몇 주인지다. 미국에 상장된 해외 기업의 예탁증서만 1이 아니다(TSM은 5).
 */
public record Instrument(Kind kind, Country country, String code, BigDecimal sharesPerUnit) {

    public enum Kind {
        STOCK,
        OTC_STOCK,
        INDEX,
        EXCHANGE_RATE,
        INDICATOR
    }

    public Instrument(Kind kind, Country country, String code) {
        this(kind, country, code, BigDecimal.ONE);
    }

    public static Instrument stock(Country country, String code) {
        return new Instrument(Kind.STOCK, country, code);
    }

    /** 같은 나라 안에서 다른 거래소(대만 장외)에 있는 종목. 출처에 따라 거래소를 구분해 물어야 한다. */
    public static Instrument otcStock(Country country, String code) {
        return new Instrument(Kind.OTC_STOCK, country, code);
    }

    /** 예탁증서일 수 있는 종목. 주식 수로 시가총액을 낼 때 sharesPerUnit으로 나눈다. */
    public static Instrument stock(Country country, String code, BigDecimal sharesPerUnit) {
        return new Instrument(Kind.STOCK, country, code, sharesPerUnit);
    }

    /** 일본은 닛케이 225(N225), 미국은 S&amp;P 500(SPX), 대만은 가권(TAIEX). */
    public static Instrument index(Country country) {
        return switch (country) {
            case JP -> new Instrument(Kind.INDEX, country, "N225");
            case US -> new Instrument(Kind.INDEX, country, "SPX");
            case TW -> new Instrument(Kind.INDEX, country, "TAIEX");
            default -> throw new IllegalArgumentException("대표 지수가 정해지지 않은 시장입니다: " + country);
        };
    }

    /** 종목·대표 지수·환율이 아닌 시장 지표(선물·금리·변동성 지수·원화가 아닌 환율·달러인덱스). country는 거래되는 시장이고 code는 우리가 붙인 이름이다. */
    public static Instrument indicator(Country country, String code) {
        return new Instrument(Kind.INDICATOR, country, code);
    }

    /** 그 나라 통화 1단위의 원화 값. */
    public static Instrument exchangeRate(Country country) {
        return new Instrument(Kind.EXCHANGE_RATE, country, country.name());
    }
}
