package kr.co.marketry.domain.auth.enums;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/** 비회원 방문자가 들어온 곳. 주소 전체는 저장하지 않고 이 다섯 가지로만 나눈다. */
public enum VisitorSource {
    NAVER,
    GOOGLE,
    DIRECT,
    /** 관리자가 쓰는 AI 비서. 정해 준 주소의 꼬리표로만 알아본다(2026-12-28). */
    ADMIN_AI,
    OTHER;

    private static final String OWN_HOST = "marketry.co.kr";
    // 이미 주소를 준 뮤즈·피클은 이름 그대로 쓰고, 새 비서는 꼬리표를 ai-이름(예: ai-duet)으로 주면 코드를 고치지 않아도 묶인다.
    private static final Set<String> ADMIN_AI_TAGS = Set.of("muse", "pickle");
    private static final String ADMIN_AI_TAG_PREFIX = "ai-";

    /**
     * 꼬리표(utm_source)가 있으면 그것을, 없으면 이전 페이지(referrer) 주소의 도메인을 본다. 둘 다 없거나 우리 사이트 안에서 온 것이면 DIRECT다.
     * 읽을 수 없는 값은 OTHER로 둔다.
     */
    public static VisitorSource from(String referrerUrl, String utmSource) {
        if (utmSource != null && !utmSource.isBlank()) {
            String tag = utmSource.strip().toLowerCase(Locale.ROOT);
            return isAdminAi(tag) ? ADMIN_AI : fromName(tag);
        }
        if (referrerUrl == null || referrerUrl.isBlank()) {
            return DIRECT;
        }
        String host = hostOf(referrerUrl.strip());
        if (host == null) {
            return OTHER;
        }
        if (host.equals(OWN_HOST) || host.endsWith("." + OWN_HOST)) {
            return DIRECT;
        }
        return fromName(host);
    }

    private static boolean isAdminAi(String tag) {
        return ADMIN_AI_TAGS.contains(tag) || tag.startsWith(ADMIN_AI_TAG_PREFIX);
    }

    private static VisitorSource fromName(String name) {
        if (name.contains("naver")) {
            return NAVER;
        }
        if (name.contains("google")) {
            return GOOGLE;
        }
        return OTHER;
    }

    private static String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
