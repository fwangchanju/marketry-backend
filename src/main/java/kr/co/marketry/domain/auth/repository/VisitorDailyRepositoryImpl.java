package kr.co.marketry.domain.auth.repository;

import static kr.co.marketry.domain.auth.entity.QVisitorDaily.visitorDaily;

import com.querydsl.core.types.Projections;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.auth.dto.AdminBotDayCountResponse;
import kr.co.marketry.domain.auth.dto.AdminBotDayNameCountResponse;
import kr.co.marketry.domain.auth.dto.AdminBotNameCountResponse;
import kr.co.marketry.domain.auth.dto.AdminDailyAccessResponse;
import kr.co.marketry.domain.auth.dto.AdminVisitorDeviceResponse;
import kr.co.marketry.domain.auth.dto.AdminVisitorHourResponse;
import kr.co.marketry.domain.auth.dto.AdminVisitorSourceResponse;
import kr.co.marketry.domain.auth.enums.VisitorDevice;
import kr.co.marketry.domain.auth.enums.VisitorSource;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

@RequiredArgsConstructor
public class VisitorDailyRepositoryImpl implements VisitorDailyRepositoryCustom {

    private final JPAQueryFactory queryFactory;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void recordBotVisit(LocalDate visitDate, String botName) {
        jdbcTemplate.update("""
                INSERT INTO bot_visit_daily (visit_date, bot_name, visit_count)
                VALUES (?, ?, 1)
                ON CONFLICT (visit_date, bot_name) DO UPDATE SET visit_count = bot_visit_daily.visit_count + 1
                """, visitDate, botName);
    }

    @Override
    public void deleteBotVisitsBefore(LocalDate before) {
        jdbcTemplate.update("DELETE FROM bot_visit_daily WHERE visit_date < ?", before);
    }

    @Override
    public List<AdminBotNameCountResponse> countBotVisitsByName(LocalDate from, LocalDate to) {
        return jdbcTemplate.query(
                """
                SELECT bot_name, SUM(visit_count) FROM bot_visit_daily
                WHERE visit_date BETWEEN ? AND ?
                GROUP BY bot_name ORDER BY SUM(visit_count) DESC, bot_name
                """, (rs, row) -> new AdminBotNameCountResponse(rs.getString(1), rs.getLong(2)), from, to);
    }

    @Override
    public List<AdminBotDayCountResponse> countBotVisitsByDate(LocalDate from, LocalDate to) {
        return jdbcTemplate.query(
                """
                SELECT visit_date, SUM(visit_count),
                  COALESCE(SUM(visit_count) FILTER (WHERE bot_name = 'headless'), 0)
                FROM bot_visit_daily
                WHERE visit_date BETWEEN ? AND ?
                GROUP BY visit_date ORDER BY visit_date
                """,
                (rs, row) ->
                        new AdminBotDayCountResponse(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getLong(3)),
                from,
                to);
    }

    /** 날짜·로봇 이름별 합. bot_visit_daily는 엔티티 없이 ON CONFLICT로 쌓는 표라 같은 파일의 다른 집계처럼 SQL로 읽는다. */
    @Override
    public List<AdminBotDayNameCountResponse> countBotVisitsByDateAndName(LocalDate from, LocalDate to) {
        return jdbcTemplate.query(
                """
                SELECT visit_date, bot_name, SUM(visit_count) FROM bot_visit_daily
                WHERE visit_date BETWEEN ? AND ?
                GROUP BY visit_date, bot_name ORDER BY visit_date, bot_name
                """,
                (rs, row) -> new AdminBotDayNameCountResponse(
                        rs.getObject(1, LocalDate.class), rs.getString(2), rs.getLong(3)),
                from,
                to);
    }

    @Override
    public void recordVisit(
            LocalDate visitDate, int visitHour, String visitorKey, VisitorSource source, VisitorDevice device) {
        jdbcTemplate.update(
                """
                INSERT INTO visitor_daily (visit_date, visitor_key, source, device, visit_hour)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (visit_date, visitor_key) DO NOTHING
                """, visitDate, visitorKey, source.name(), device == null ? null : device.name(), visitHour);
    }

    @Override
    public List<AdminVisitorDeviceResponse> countVisitorsByDevice(LocalDate from, LocalDate to) {
        return queryFactory
                .select(Projections.constructor(
                        AdminVisitorDeviceResponse.class, visitorDaily.device, visitorDaily.id.visitorKey.count()))
                .from(visitorDaily)
                .where(visitorDaily.id.visitDate.between(from, to), visitorDaily.device.isNotNull())
                .groupBy(visitorDaily.device)
                .fetch();
    }

    @Override
    public List<AdminVisitorHourResponse> countVisitorsByHour(LocalDate from, LocalDate to) {
        return queryFactory
                .select(Projections.constructor(
                        AdminVisitorHourResponse.class, visitorDaily.visitHour, visitorDaily.id.visitorKey.count()))
                .from(visitorDaily)
                .where(visitorDaily.id.visitDate.between(from, to), visitorDaily.visitHour.isNotNull())
                .groupBy(visitorDaily.visitHour)
                .fetch();
    }

    @Override
    public List<AdminVisitorSourceResponse> countVisitorsBySource(LocalDate from, LocalDate to) {
        return queryFactory
                .select(Projections.constructor(
                        AdminVisitorSourceResponse.class, visitorDaily.source, visitorDaily.id.visitorKey.count()))
                .from(visitorDaily)
                .where(visitorDaily.id.visitDate.between(from, to), visitorDaily.source.isNotNull())
                .groupBy(visitorDaily.source)
                .fetch();
    }

    @Override
    public List<AdminDailyAccessResponse> countVisitorsByDate(LocalDate from, LocalDate to) {
        return queryFactory
                .select(Projections.constructor(
                        AdminDailyAccessResponse.class, visitorDaily.id.visitDate, visitorDaily.id.visitorKey.count()))
                .from(visitorDaily)
                .where(visitorDaily.id.visitDate.between(from, to))
                .groupBy(visitorDaily.id.visitDate)
                .orderBy(visitorDaily.id.visitDate.asc())
                .fetch();
    }
}
