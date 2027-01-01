package kr.co.marketry.domain.stock.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 일정의 종류. 발표 시각이 정해진 종류만 번호 앞머리·현지 시각·출처를 갖고, 계산하는 일정과 휴장은 비워 둔다. */
@Getter
@RequiredArgsConstructor
public enum MarketEventKind {
    // BOJ와 금통위는 발표 시각을 미리 정해 두지 않아 사용자가 정한 시각을 쓴다.
    FOMC(
            "fomc",
            "FOMC",
            "미국",
            "fed:",
            "America/New_York",
            LocalTime.of(14, 0),
            "https://www.federalreserve.gov/monetarypolicy/fomccalendars.htm",
            "FOMC statement"),
    ECB(
            "ecb",
            "ECB",
            "유럽",
            "ecb:",
            "Europe/Berlin",
            LocalTime.of(14, 15),
            "https://www.ecb.europa.eu/press/calendars/mgcgc/html/index.en.html",
            "ECB monetary policy decision"),
    BOJ(
            "boj",
            "BOJ",
            "일본",
            "boj:",
            "Asia/Tokyo",
            LocalTime.of(11, 45),
            "https://www.boj.or.jp/en/mopo/mpmsche_minu/",
            "BOJ monetary policy meeting"),
    BOK(
            "bok",
            "금통위",
            "한국",
            "bok:",
            "Asia/Seoul",
            LocalTime.of(9, 45),
            "https://www.bok.or.kr/portal/singl/crncyPolicyDrcMtg/listYear.do?menuNo=200755&mtgSe=A",
            "한국은행 통화정책방향 결정회의"),
    CPI(
            "cpi",
            "CPI",
            "미국",
            "fred:10:",
            "America/New_York",
            LocalTime.of(8, 30),
            "https://www.bls.gov/schedule/news_release/cpi.htm",
            "Consumer Price Index"),
    PPI(
            "ppi",
            "PPI",
            "미국",
            "fred:46:",
            "America/New_York",
            LocalTime.of(8, 30),
            "https://www.bls.gov/schedule/news_release/ppi.htm",
            "Producer Price Index"),
    JOBS(
            "jobs",
            "고용보고서",
            "미국",
            "fred:50:",
            "America/New_York",
            LocalTime.of(8, 30),
            "https://www.bls.gov/schedule/news_release/empsit.htm",
            "Employment Situation"),
    // 발표 시각은 BEA 달력 파일에 적힌 것을 쓴다.
    PCE(
            "pce",
            "PCE",
            "미국",
            "bea:",
            "America/New_York",
            null,
            "https://www.bea.gov/news/schedule/ics/online-calendar-subscription.ics",
            "Personal Income and Outlays"),
    EXPIRY("expiry"),
    MSCI("msci"),
    YEAR_END("yearend"),
    EXPORT("export"),
    DEADLINE("deadline"),
    CLOSED("closed"),
    EARLY_CLOSE("earlyClose"),
    LATE_OPEN("lateOpen");

    @JsonValue
    private final String code;

    private final String title;
    private final String country;
    private final String idPrefix;
    private final String zoneId;
    private final LocalTime releaseTime;
    private final String sourceUrl;
    private final String sourceTitle;

    MarketEventKind(String code) {
        this(code, null, null, null, null, null, null, null);
    }

    public ZoneId zone() {
        return ZoneId.of(zoneId);
    }

    public static MarketEventKind codeOf(String code) {
        return Arrays.stream(values())
                .filter(kind -> kind.code.equals(code))
                .findFirst()
                .orElseThrow();
    }
}
