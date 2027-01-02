package kr.co.marketry.domain.stock.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import lombok.With;

/**
 * 일정 하나. HOME과 사용자의 캘린더가 똑같이 받는다. id는 캘린더가 메모와 별을 잇는 열쇠라 모양을 바꾸면 안 된다.
 *
 * <p>date는 그 국가의 날짜이고 koreaTime은 한국 시각이다. 시각이 없는 일정은 koreaTime이 null이고 allDay다. 수출입과 실적 마감은 매번 같은
 * id를 쓰므로 id와 date를 함께 봐야 하나로 정해진다.
 *
 * @param detail 제목만으로 모자랄 때의 설명. 없으면 null
 * @param sequence 출처가 매기는 수정 번호. PCE만 있다
 * @param previousIds 날짜가 바뀐 일정의 옛 id
 * @param value 이번에 발표된 숫자. 숫자를 받지 않는 종류이거나 아직 발표 전이면 null. CPI·PPI는 전년 대비 %, 고용보고서는 늘어난 일자리(천 명),
 *     금리 결정은 금리 %다
 * @param previousValue 바로 앞 달의 숫자. 금리 결정은 이 결정 전까지의 금리다. 아직 모르면 null
 * @param shownUntil HOME이 이 발표를 남겨 두는 마지막 한국 날짜. 그날만 보이는 일정이면 null
 */
@With
public record MarketEvent(
        String id,
        MarketEventKind kind,
        String title,
        String detail,
        String country,
        LocalDate date,
        OffsetDateTime koreaTime,
        boolean allDay,
        boolean cancelled,
        Integer sequence,
        String sourceUrl,
        String sourceTitle,
        List<String> previousIds,
        BigDecimal value,
        BigDecimal previousValue,
        LocalDate shownUntil) {

    /** 현지 발표일로 만드는 일정. 시각은 종류마다 정해져 있다. */
    public static MarketEvent release(MarketEventKind kind, LocalDate date) {
        return release(
                kind,
                kind.getIdPrefix() + date,
                ZonedDateTime.of(date, kind.getReleaseTime(), kind.zone()).toOffsetDateTime(),
                null);
    }

    public static MarketEvent release(MarketEventKind kind, String id, OffsetDateTime time, Integer sequence) {
        return new MarketEvent(
                id,
                kind,
                kind.getTitle(),
                null,
                kind.getCountry(),
                time.atZoneSameInstant(kind.zone()).toLocalDate(),
                toKoreaTime(time),
                false,
                false,
                sequence,
                kind.getSourceUrl(),
                kind.getSourceTitle(),
                List.of(),
                null,
                null,
                null);
    }

    /** 계산한 일정과 휴장. time이 null이면 정해진 시각이 없는 일정이다. */
    public static MarketEvent of(
            MarketEventKind kind,
            String id,
            String title,
            String detail,
            String country,
            LocalDate date,
            OffsetDateTime time) {
        return new MarketEvent(
                id,
                kind,
                title,
                detail,
                country,
                date,
                time == null ? null : toKoreaTime(time),
                time == null,
                false,
                null,
                null,
                null,
                List.of(),
                null,
                null,
                null);
    }

    public MarketEvent cancel() {
        return withCancelled(true);
    }

    public MarketEvent replacing(String previousId) {
        return withPreviousIds(List.of(previousId));
    }

    /** 한국 달력에 적히는 날짜. */
    public LocalDate koreaDate() {
        return koreaTime == null ? date : koreaTime.toLocalDate();
    }

    private static OffsetDateTime toKoreaTime(OffsetDateTime time) {
        return time.atZoneSameInstant(Zone.KST.zoneId()).toOffsetDateTime();
    }
}
