package kr.co.marketry.domain.notification.dto;

import java.util.Set;
import kr.co.marketry.common.enums.Country;

/** 지금 적용되는 텔레그램 발송 계획 — 저장된 설정이 있으면 그 값, 없으면 꺼짐과 서버 설정값. countries는 켜 둔 나라다. */
public record TelegramSendPlan(boolean enabled, int sendMinute, int sendIntervalMinutes, Set<Country> countries) {

    public boolean sends(Country country) {
        return enabled && countries.contains(country);
    }
}
