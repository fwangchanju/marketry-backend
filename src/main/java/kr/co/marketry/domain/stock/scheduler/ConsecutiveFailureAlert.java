package kr.co.marketry.domain.stock.scheduler;

import java.time.LocalDate;
import lombok.Getter;

/** 5분 간격 수집의 연속 실패를 세고 언제 알릴지 정한다. 3회(15분)에 처음 알리고, 이어지면 12회(1시간)마다 다시 알린다. */
class ConsecutiveFailureAlert {
    private static final int ALERT_AFTER_FAILURES = 3;
    private static final int REALERT_EVERY_FAILURES = 12;

    @Getter
    private int count;

    private LocalDate failureDate;

    /** 실패를 한 번 더 세고, 이번에 알려야 하면 true다. */
    boolean record() {
        count++;
        return count >= ALERT_AFTER_FAILURES && (count - ALERT_AFTER_FAILURES) % REALERT_EVERY_FAILURES == 0;
    }

    /** 하루 안에서 이어진 실패만 센다. 날이 바뀌면 처음부터 다시 센다. */
    boolean record(LocalDate date) {
        if (date.equals(failureDate) == false) {
            failureDate = date;
            count = 0;
        }
        return record();
    }

    void reset() {
        count = 0;
    }
}
