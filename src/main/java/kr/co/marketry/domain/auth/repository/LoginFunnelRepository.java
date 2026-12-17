package kr.co.marketry.domain.auth.repository;

import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** login_funnel_daily는 엔티티 없이 ON CONFLICT로 쌓는 표라 bot_visit_daily처럼 SQL로 쓰고 읽는다. */
@Repository
@RequiredArgsConstructor
public class LoginFunnelRepository {
    private final JdbcTemplate jdbcTemplate;

    public void record(LocalDate date, String step, String provider) {
        // 날짜·단계·제공자별 단일 행을 증가시키는 PostgreSQL upsert는 JPQL/QueryDSL로 표현할 수 없다.
        jdbcTemplate.update("""
                INSERT INTO login_funnel_daily (metric_date, step, provider, event_count)
                VALUES (?, ?, ?, 1)
                ON CONFLICT (metric_date, step, provider)
                DO UPDATE SET event_count = login_funnel_daily.event_count + 1
                """, date, step, provider);
    }

    public List<Row> sumByStepAndProvider(LocalDate from, LocalDate to) {
        return jdbcTemplate.query("""
                SELECT step, provider, SUM(event_count) FROM login_funnel_daily
                WHERE metric_date BETWEEN ? AND ?
                GROUP BY step, provider
                """, (rs, row) -> new Row(rs.getString(1), rs.getString(2), rs.getLong(3)), from, to);
    }

    public void purgeBefore(LocalDate before) {
        jdbcTemplate.update("DELETE FROM login_funnel_daily WHERE metric_date < ?", before);
    }

    public record Row(String step, String provider, long count) {}
}
