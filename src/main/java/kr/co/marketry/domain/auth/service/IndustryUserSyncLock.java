package kr.co.marketry.domain.auth.service;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

/** 가입·업종·신규 종목 전파와 거래 정지 분류를 한 번에 하나씩만 돌게 하는 잠금. 부른 트랜잭션이 끝나면 풀린다. */
public final class IndustryUserSyncLock {
    private static final long LOCK_KEY = 941270361L;

    private IndustryUserSyncLock() {}

    // pg_advisory_xact_lock — PostgreSQL 트랜잭션 잠금. JPQL/QueryDSL에는 대응하는 문법이 없다.
    public static void acquire(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {
            try (var statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                statement.setLong(1, LOCK_KEY);
                statement.execute();
            }
            return null;
        });
    }
}
