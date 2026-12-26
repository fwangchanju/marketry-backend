package kr.co.marketry.domain.stock.enums;

import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * HOME의 간밤 지표. 이름은 화면이 지표를 고르는 키라 바꾸면 프론트도 함께 바꾼다. 화면에 보이는 이름·소수 자리·국기는 프론트가 정한다.
 *
 * <p>allDay는 한국 20시에도 거래 중인 것(선물·환율)이다. 나머지는 미국 정규장 종가가 그날의 마지막 값이다. charted는 화면이 하루 선을 그리는
 * 것이고, 나머지는 숫자만 보여 5분 가격을 내보내지 않는다.
 */
@Getter
@RequiredArgsConstructor
public enum OvernightIndicator {
    SP500_FUTURES(Instrument.indicator(Country.US, "SP500_FUTURES"), true, true),
    SOXX(Instrument.stock(Country.US, "SOXX"), false, true),
    NIKKEI225_FUTURES(Instrument.indicator(Country.US, "NIKKEI225_FUTURES"), true, true),
    EWY(Instrument.stock(Country.US, "EWY"), false, true),
    US_TREASURY_10Y(Instrument.indicator(Country.US, "US_TREASURY_10Y"), false, true),
    WTI_FUTURES(Instrument.indicator(Country.US, "WTI_FUTURES"), true, true),
    NASDAQ100_FUTURES(Instrument.indicator(Country.US, "NASDAQ100_FUTURES"), true, false),
    RUSSELL2000_FUTURES(Instrument.indicator(Country.US, "RUSSELL2000_FUTURES"), true, false),
    NVIDIA(Instrument.stock(Country.US, "NVDA"), false, false),
    MICRON(Instrument.stock(Country.US, "MU"), false, false),
    GOLD_FUTURES(Instrument.indicator(Country.US, "GOLD_FUTURES"), true, false),
    COPPER_FUTURES(Instrument.indicator(Country.US, "COPPER_FUTURES"), true, false),
    USD_KRW(Instrument.exchangeRate(Country.US), true, false),
    VIX(Instrument.indicator(Country.US, "VIX"), false, false);

    // Instrument는 모든 필드가 바뀌지 않는 record다.
    @SuppressWarnings("ImmutableEnumChecker")
    private final Instrument instrument;

    private final boolean allDay;
    private final boolean charted;
}
