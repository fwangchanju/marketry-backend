package kr.co.marketry.domain.auth.dto;

import java.util.List;

/** 기간 안의 로그인 단계별 합과 제공자별 합. 시작했지만 결과가 없는 것(중간에 그만둠)은 화면이 계산한다. */
public record AdminLoginFunnelResponse(
        long opens, long starts, long successes, long cancels, long failures, List<Provider> byProvider) {

    public record Provider(String provider, long starts, long successes, long cancels, long failures) {}
}
