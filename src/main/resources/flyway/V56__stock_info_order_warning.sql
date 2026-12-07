-- 키움 종목 정보(ka10099)의 투자 유의 구분(orderWarning) 값을 그대로 담는 칸. 투자경고·위험 등으로 NXT 거래가 막힌 종목과
-- 사유를 NXT 단독 시간대 팝업에 보여 주는 데 쓴다. 값의 뜻은 키움 문서에 없어 운영 값으로 먼저 확인한다(2026-12-07).
-- 아침 7시 종목 정보 동기화가 채우기 전의 행은 NULL이다.
ALTER TABLE stock_info ADD COLUMN order_warning VARCHAR(10);
