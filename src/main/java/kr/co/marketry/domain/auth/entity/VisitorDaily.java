package kr.co.marketry.domain.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import kr.co.marketry.domain.auth.enums.VisitorDevice;
import kr.co.marketry.domain.auth.enums.VisitorSource;
import lombok.Getter;

/**
 * 비회원 방문자의 날짜별 기록 — 방문자 한 명당 하루에 한 줄이다. 행은 {@code VisitorDailyRepository.recordVisit}로만 만들고,
 * 이 엔티티는 집계와 오래된 행 삭제용이다.
 */
@Entity
@Table(name = "visitor_daily")
@Getter
public class VisitorDaily {

    @EmbeddedId
    private VisitorDailyId id;

    /** 들어온 곳. 출처를 기록하기 전의 행은 비어 있다. */
    @Enumerated(EnumType.STRING)
    private VisitorSource source;

    /** 본 화면 종류(PC·MOBILE). 기록을 시작하기 전(2026-12-04)의 행과 알 수 없는 요청은 비어 있다. */
    @Enumerated(EnumType.STRING)
    private VisitorDevice device;

    /** 그날 처음 들어온 시각(KST, 0~23시). 기록을 시작하기 전(2026-12-16)의 행은 비어 있다. */
    @Column(name = "visit_hour")
    private Integer visitHour;

    protected VisitorDaily() {}
}
