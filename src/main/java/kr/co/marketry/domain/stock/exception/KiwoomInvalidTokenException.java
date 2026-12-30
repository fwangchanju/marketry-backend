package kr.co.marketry.domain.stock.exception;

import kr.co.marketry.common.exception.BadRequestException;

/** 키움이 접근 토큰을 거부했다는 신호 전용. 새 토큰으로도 안 되면 호출부에는 원래 실패를 던진다. */
public class KiwoomInvalidTokenException extends RuntimeException {
    private final BadRequestException failure;

    public KiwoomInvalidTokenException(BadRequestException failure) {
        super(failure);
        this.failure = failure;
    }

    public BadRequestException failure() {
        return failure;
    }
}
