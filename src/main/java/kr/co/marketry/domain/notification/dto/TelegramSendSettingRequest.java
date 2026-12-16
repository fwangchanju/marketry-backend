package kr.co.marketry.domain.notification.dto;

import java.util.Set;
import kr.co.marketry.common.enums.Country;

/** countries는 정기 발송을 켤 나라다. 나라별 스위치가 없던 옛 화면은 보내지 않으므로(null) 그때는 저장된 나라를 그대로 둔다. */
public record TelegramSendSettingRequest(
        boolean enabled, int sectorSendMinute, int sectorSendIntervalMinutes, Set<Country> countries) {}
