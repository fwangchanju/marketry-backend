-- 비회원 방문을 PC·MOBILE로 나누는 칸. 화면이 사이트의 MOBILE 판정(화면 폭 768px 이하)과 같은 기준으로 알려 준다.
-- 기록을 시작하기 전의 행과 알 수 없는 요청은 NULL로 두고 기기 집계에서 뺀다(2026-12-04).
ALTER TABLE visitor_daily ADD COLUMN device VARCHAR(10);
