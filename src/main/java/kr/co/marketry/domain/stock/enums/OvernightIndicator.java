package kr.co.marketry.domain.stock.enums;

import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * HOME의 간밤 지표. 이름은 화면이 지표를 고르는 키라 바꾸면 프론트도 함께 바꾼다. 화면에 보이는 이름·소수 자리·국기는 프론트가 정한다.
 *
 * <p>allDay는 한국 20시에도 거래 중인 것(선물·환율·달러인덱스)이다. 나머지는 미국 정규장 종가가 그날의 마지막 값이다.
 *
 * <p>출처에 한 번에 물어볼 수 있는 수(20개)를 넘기지 않는다.
 */
@Getter
@RequiredArgsConstructor
public enum OvernightIndicator {
    SP500_FUTURES(Instrument.indicator(Country.US, "SP500_FUTURES"), true),
    DOW_FUTURES(Instrument.indicator(Country.US, "DOW_FUTURES"), true),
    NASDAQ100_FUTURES(Instrument.indicator(Country.US, "NASDAQ100_FUTURES"), true),
    RUSSELL2000_FUTURES(Instrument.indicator(Country.US, "RUSSELL2000_FUTURES"), true),
    VIX(Instrument.indicator(Country.US, "VIX"), false),
    SOXX(Instrument.stock(Country.US, "SOXX"), false),
    NVIDIA(Instrument.stock(Country.US, "NVDA"), false),
    BROADCOM(Instrument.stock(Country.US, "AVGO"), false),
    MICRON(Instrument.stock(Country.US, "MU"), false),
    SANDISK(Instrument.stock(Country.US, "SNDK"), false),
    EWY(Instrument.stock(Country.US, "EWY"), false),
    NIKKEI225_FUTURES(Instrument.indicator(Country.US, "NIKKEI225_FUTURES"), true),
    USD_KRW(Instrument.exchangeRate(Country.US), true),
    USD_JPY(Instrument.indicator(Country.US, "USD_JPY"), true),
    US_TREASURY_10Y(Instrument.indicator(Country.US, "US_TREASURY_10Y"), false),
    DOLLAR_INDEX(Instrument.indicator(Country.US, "DOLLAR_INDEX"), true),
    WTI_FUTURES(Instrument.indicator(Country.US, "WTI_FUTURES"), true),
    GOLD_FUTURES(Instrument.indicator(Country.US, "GOLD_FUTURES"), true),
    COPPER_FUTURES(Instrument.indicator(Country.US, "COPPER_FUTURES"), true);

    // Instrument는 모든 필드가 바뀌지 않는 record다.
    @SuppressWarnings("ImmutableEnumChecker")
    private final Instrument instrument;

    private final boolean allDay;
}
