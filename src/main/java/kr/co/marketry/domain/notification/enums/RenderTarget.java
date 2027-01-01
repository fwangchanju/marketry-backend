package kr.co.marketry.domain.notification.enums;

import java.util.Optional;

// 캡처할 프론트 페이지와 그 안에서 스크린샷 찍을 영역(data-captureid, 프론트와 값 합의)
public enum RenderTarget {
    // 지도 페이지 모바일 캡처와 같은 9:16 판. 프론트가 capture=mobile일 때 렌더러가 공통 캡처 함수를 호출한다.
    MAP_MOBILE("/map/korea?capture=mobile", "map-mobile-capture"),
    JAPAN_MAP_MOBILE("/map/japan?capture=mobile", "map-mobile-capture"),
    USA_MAP_MOBILE("/map/usa?capture=mobile", "map-mobile-capture"),
    TAIWAN_MAP_MOBILE("/map/taiwan?capture=mobile", "map-mobile-capture");

    private static final String CAPTURE_ATTRIBUTE = "data-captureid";

    private final String path;
    private final String captureId;

    RenderTarget(String path, String captureId) {
        this.path = path;
        this.captureId = captureId;
    }

    public String path() {
        return path;
    }

    // 등락률 기준을 주소에 붙인다. 기준 지정은 프론트의 capture=mobile 판만 읽는다.
    public String path(Optional<RenderBasis> basis) {
        return basis.map(value -> path + "&basis=" + value.queryValue()).orElse(path);
    }

    public String selector() {
        return "[" + CAPTURE_ATTRIBUTE + "='" + captureId + "']";
    }
}
