-- 정기 발송을 나라별로 켜고 끄는 칸. enabled는 전체 스위치로 그대로 두고, 전체가 켜져 있고 그 나라도 켜져 있을 때만 보낸다.
-- 지금까지는 전체 스위치 하나로 네 나라를 함께 보냈으므로 모두 켠 값으로 시작해 발송이 달라지지 않게 한다(2026-12-16).
ALTER TABLE telegram_send_setting ADD COLUMN korea_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE telegram_send_setting ADD COLUMN japan_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE telegram_send_setting ADD COLUMN taiwan_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE telegram_send_setting ADD COLUMN usa_enabled BOOLEAN NOT NULL DEFAULT TRUE;
