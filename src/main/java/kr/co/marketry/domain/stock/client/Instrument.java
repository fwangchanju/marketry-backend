package kr.co.marketry.domain.stock.client;

import kr.co.marketry.common.enums.Country;

/**
 * 시세를 받을 대상. 출처와 상관없는 우리 표기다. 출처의 표기(예: 도쿄 종목 접미사, 지수 기호)로 바꾸는 일은 각 출처의 연결 코드가 한다.
 *
 * <p>종목의 code는 우리 DB에 저장된 종목 코드 그대로다(일본 4자리, 미국 BRK-B 형식). 지수는 시장마다 대표 지수 하나이고 code는
 * {@link #index}가 정한다. 환율은 그 나라 통화를 원화로 바꾼 값이다.
 */
public record Instrument(Kind kind, Country country, String code) {

    public enum Kind {
        STOCK,
        INDEX,
        EXCHANGE_RATE
    }

    public static Instrument stock(Country country, String code) {
        return new Instrument(Kind.STOCK, country, code);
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

    /** 그 나라 통화 1단위의 원화 값. */
    public static Instrument exchangeRate(Country country) {
        return new Instrument(Kind.EXCHANGE_RATE, country, country.name());
    }
}
