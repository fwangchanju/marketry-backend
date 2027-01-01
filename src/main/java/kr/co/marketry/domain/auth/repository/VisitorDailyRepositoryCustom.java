package kr.co.marketry.domain.auth.repository;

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

public interface VisitorDailyRepositoryCustom {

    /**
     * 그날의 방문자를 기록한다 — 이미 기록된 방문자면 아무것도 하지 않는다.
     * 같은 방문자의 요청이 동시에 와도 한 행만 생기도록 DB가 한 번에 처리하며, 출처는 그날 처음 기록한 값이 남는다(PostgreSQL의 ON CONFLICT DO NOTHING은 JPQL로 쓸 수 없다).
     */
    void recordBotVisit(LocalDate visitDate, String botName);

    /** 보관 기간이 지난 날짜의 로봇 방문 횟수를 지운다. bot_visit_daily는 엔티티가 없는 표라 SQL로 지운다. */
    void deleteBotVisitsBefore(LocalDate before);

    List<AdminBotNameCountResponse> countBotVisitsByName(LocalDate from, LocalDate to);

    List<AdminBotDayCountResponse> countBotVisitsByDate(LocalDate from, LocalDate to);

    List<AdminBotDayNameCountResponse> countBotVisitsByDateAndName(LocalDate from, LocalDate to);

    void recordVisit(LocalDate visitDate, int visitHour, String visitorKey, VisitorSource source, VisitorDevice device);

    /** 기간 안의 비회원 방문을 출처별로 센다. 출처를 기록하기 전의 행은 빠지고, 방문이 없는 출처도 빠진다. */
    List<AdminVisitorSourceResponse> countVisitorsBySource(LocalDate from, LocalDate to);

    /** 기간 안의 비회원 방문을 화면 종류별로 센다. 기기를 기록하기 전의 행은 빠지고, 방문이 없는 종류도 빠진다. */
    List<AdminVisitorDeviceResponse> countVisitorsByDevice(LocalDate from, LocalDate to);

    /** 기간 안의 비회원 방문을 그날 처음 들어온 시각별로 센다. 시각을 기록하기 전의 행은 빠지고, 방문이 없는 시각도 빠진다. */
    List<AdminVisitorHourResponse> countVisitorsByHour(LocalDate from, LocalDate to);

    /** 날짜별 서로 다른 비회원 방문자 수를 센다. 방문자가 없는 날은 빠진다. */
    List<AdminDailyAccessResponse> countVisitorsByDate(LocalDate from, LocalDate to);
}
