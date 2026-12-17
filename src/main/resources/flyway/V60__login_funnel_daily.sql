-- 로그인 단계별 횟수(날짜·단계·제공자별). 로그인 창 열림·시작·성공·취소·실패를 세어 어디서 끊기는지 본다.
-- 사람을 구분하는 값(IP·해시·회원 번호)은 남기지 않는다. 창 열림은 제공자가 없어 빈 글자로 둔다.
CREATE TABLE login_funnel_daily (
    metric_date DATE NOT NULL,
    step VARCHAR(10) NOT NULL,
    provider VARCHAR(10) NOT NULL DEFAULT '',
    event_count INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT pk_login_funnel_daily PRIMARY KEY (metric_date, step, provider)
);
