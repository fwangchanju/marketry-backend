package kr.co.marketry.common.exception;

import java.util.Arrays;
import java.util.stream.Collectors;
import lombok.Getter;

public abstract sealed class BusinessException extends RuntimeException
        permits BadRequestException, NotFoundException, ConflictException, EscalateException {

    @Getter
    private final ErrorCode errorCode;

    private final Object[] args;

    private static final String LOG_DELIMITER = "|";

    protected BusinessException(ErrorCode errorCode, Object... args) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
        this.args = args;
    }

    protected BusinessException(ErrorCode errorCode, Throwable cause, Object... args) {
        super(errorCode.getMessage(), cause);
        this.errorCode = errorCode;
        this.args = args;
    }

    public String createLogMessage() {

        if (args == null || args.length == 0) {

            return String.format("[%s] %s", errorCode.name(), getMessage());
        } else {

            String context = Arrays.stream(args).map(String::valueOf).collect(Collectors.joining(LOG_DELIMITER));
            return String.format("[%s] %s | context : %s", errorCode.name(), getMessage(), context);
        }
    }

    public String getCauseMessage() {
        if (getCause() == null) {
            return "";
        }
        return String.format(
                        "\ncause: %s\n%s",
                        getCause().getClass().getSimpleName(), getCause().getMessage())
                + kiwoomDetail(getCause());
    }

    // 키움이 돌려준 오류 문구(예: "서비스를 처리하는 중에 오류가 발생했습니다[1631]")를 알림에 붙인다. 없으면 로그를 뒤져야
    // 원인을 알 수 있었다(2026-12-01 ka20001 반복 실패). 인자는 api-id와 키움의 return_msg뿐이라 비밀값이 없다.
    private static String kiwoomDetail(Throwable cause) {
        if (cause instanceof BusinessException business
                && business.errorCode == ErrorCode.KIWOOM_ERROR_RESPONSE
                && business.args != null
                && business.args.length > 0) {
            return "\n상세: " + Arrays.stream(business.args).map(String::valueOf).collect(Collectors.joining(" | "));
        }
        return "";
    }
}
