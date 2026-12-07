-- 텔레그램 이미지 발송값의 설정 이름을 관리 기본값(default_preference)과 같은 항목 이름으로 바꾼다
-- ('heatmap.boxSizeMarketCapRatio' → 'boxSizeMarketCapRatio'). 화면의 저장 이름 정리(2026-12-07, 시장.모드.항목 규칙)와 함께 한다.
-- 화면은 옛 이름도 읽으므로(telegramPreferenceItems) 이 변경 전후 어느 쪽이 먼저 배포돼도 발송값이 기본값으로 돌아가지 않는다.
-- 같은 항목 이름이 이미 있으면 그 값을 남긴다.
UPDATE telegram_image_setting
SET payload = jsonb_set(
        payload,
        '{preferences}',
        (
            SELECT COALESCE(jsonb_object_agg(item, value), '{}'::jsonb)
            FROM (
                SELECT DISTINCT ON (item) item, value
                FROM (
                    SELECT CASE WHEN key LIKE 'heatmap.%' THEN substring(key FROM 9) ELSE key END AS item,
                           value,
                           CASE WHEN key LIKE 'heatmap.%' THEN 1 ELSE 0 END AS priority
                    FROM jsonb_each(payload -> 'preferences')
                ) renamed
                ORDER BY item, priority
            ) chosen
        ))
WHERE jsonb_typeof(payload -> 'preferences') = 'object';
