package kr.co.marketry.domain.auth.repository;

import static kr.co.marketry.domain.auth.entity.QUserAccount.userAccount;

import com.querydsl.core.types.dsl.BooleanExpression;
import kr.co.marketry.domain.auth.entity.UserAccount;

// 회원 관리(목록·집계·내보내기)에는 실제 가입 회원만 센다 — 로컬 테스트 회원과 시스템 회원은 따로 관리한다.
// 연동 값으로 거르므로 나중에 시스템 회원이 더 생겨도(예: 거래소 공개본 계정) 자동으로 빠진다.
final class ManagedMember {
    private ManagedMember() {}

    static BooleanExpression condition() {
        return userAccount
                .issuer
                .isNull()
                .or(userAccount.issuer.notIn(UserAccount.LOCAL_TEST_ISSUER, UserAccount.SYSTEM_ISSUER));
    }
}
