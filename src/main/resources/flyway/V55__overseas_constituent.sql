-- 일본·미국 지수에서 이미 본 구성 종목. 목록 파일을 고쳐 배포하면 서버가 켜질 때 이 표와 비교해, 처음 보는 종목만 "신규 편입" 업종에 넣는다.
-- 이 표가 없으면 회원이 분류에서 뺀 편입 종목이 배포할 때마다 다시 들어온다(2026-12-06). 빠진 종목은 지워, 다시 편입되면 새로 본 것으로 친다.
CREATE TABLE overseas_constituent (
    market VARCHAR(10) NOT NULL,
    stock_code VARCHAR(20) NOT NULL,
    first_seen_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (market, stock_code)
);
