package kr.co.marketry.domain.auth.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.client.RestClientResponseException;

/**
 * 로그인 실패 원인을 로그에 남길 수 있는 말로 바꾼다. 제공자 응답과 예외 메시지에는 인증 코드·토큰·이메일이 섞일 수 있어 원문은 쓰지 않고,
 * 응답 상태와 정해진 형식의 오류 코드, 예외 종류만 남긴다.
 */
public final class LoginFailureCause {

    private static final String UNKNOWN = "알 수 없는 형식";
    private static final Pattern ERROR_NAME = Pattern.compile("[a-z_]{1,40}");
    private static final Pattern ERROR_CODE = Pattern.compile("[A-Z]{0,5}-?[0-9]{1,6}");
    private static final Pattern ERROR_NAME_FIELD = Pattern.compile("\"error\"\\s*:\\s*\"([a-z_]{1,40})\"");
    private static final Pattern ERROR_CODE_FIELD = Pattern.compile(
            "\"(?:error_code|errorCode|resultcode|code)\"\\s*:\\s*\"?([A-Z]{0,5}-?[0-9]{1,6})\"?\\s*[,}]");

    private LoginFailureCause() {}

    /** 제공자가 준 오류 이름(invalid_grant 등)이나 번호(KOE320, 024 등)만 통과시킨다. */
    public static String safeCode(String value) {
        if (value == null || value.isBlank()) {
            return "없음";
        }
        return ERROR_NAME.matcher(value).matches() || ERROR_CODE.matcher(value).matches() ? value : UNKNOWN;
    }

    static String describe(Exception e) {
        if (e instanceof RestClientResponseException response) {
            String body = response.getResponseBodyAsString();
            return "HTTP " + response.getStatusCode().value() + find(ERROR_NAME_FIELD, body)
                    + find(ERROR_CODE_FIELD, body);
        }
        String type = e.getClass().getSimpleName();
        return e.getCause() == null
                ? type
                : type + "(" + e.getCause().getClass().getSimpleName() + ")";
    }

    private static String find(Pattern pattern, String body) {
        Matcher matcher = pattern.matcher(body);
        return matcher.find() ? " " + matcher.group(1) : "";
    }
}
