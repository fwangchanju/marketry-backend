package kr.co.marketry.domain.stock.exception;

/**
 * 시세 출처가 HTTP 오류로 응답했을 때 연결 코드가 던지는 예외. 수집기는 출처를 몰라도 호출 제한인지 알 수 있다. 응답 내용이 비정상인 경우는
 * 이 예외가 아니라 연결 코드가 원래 던지던 예외 그대로다.
 */
public class QuoteFetchException extends RuntimeException {
    private final String status;
    private final boolean rateLimited;

    public QuoteFetchException(String status, boolean rateLimited, RuntimeException cause) {
        super(cause.getMessage(), cause);
        this.status = status;
        this.rateLimited = rateLimited;
    }

    /** 출처가 돌려준 상태(예: "429 TOO_MANY_REQUESTS"). 로그용. */
    public String status() {
        return status;
    }

    public boolean rateLimited() {
        return rateLimited;
    }

    /** 실패 사유로 보여 줄 예외 이름. 이 예외면 출처가 던진 원래 예외 이름을 써서 바꾸기 전과 같은 사유가 나가게 한다. */
    public static String reasonOf(RuntimeException failure) {
        Throwable source =
                failure instanceof QuoteFetchException && failure.getCause() != null ? failure.getCause() : failure;
        return source.getClass().getSimpleName();
    }
}
