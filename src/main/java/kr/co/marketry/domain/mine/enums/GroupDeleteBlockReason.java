package kr.co.marketry.domain.mine.enums;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 업종을 삭제할 수 없는 이유. */
public enum GroupDeleteBlockReason {
    PROTECTED, // 신규 상장·거래 정지·미분류
    @JsonProperty("HAS_SUB_SECTORS") // 그때 열려 있던 화면이 아는 값이라 한동안 옛 이름으로 보낸다
    HAS_SUB_GROUPS // 하위 업종이 있다
}
