-- 비회원이 그날 처음 들어온 시각(KST, 0~23시). 시간대별 방문 수를 보는 데만 쓰고 분·초는 저장하지 않는다.
-- 기록을 시작하기 전의 행은 NULL로 두고 시간대 집계에서 뺀다(2026-12-16).
ALTER TABLE visitor_daily ADD COLUMN visit_hour INTEGER;
