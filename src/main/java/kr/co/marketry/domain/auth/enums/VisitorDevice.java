package kr.co.marketry.domain.auth.enums;

import java.util.Locale;

/** 비회원 방문자가 본 화면 종류. 화면이 사이트의 MOBILE 판정(폭 768px 이하)과 같은 기준으로 X-Visit-Device에 실어 보낸다. */
public enum VisitorDevice {
    PC,
    MOBILE;

    /** 헤더 값을 읽는다. 없거나 모르는 값이면 null이다(기기 집계에서 빠진다). */
    public static VisitorDevice from(String header) {
        if (header == null) {
            return null;
        }
        return switch (header.strip().toLowerCase(Locale.ROOT)) {
            case "pc" -> PC;
            case "mobile" -> MOBILE;
            default -> null;
        };
    }
}
