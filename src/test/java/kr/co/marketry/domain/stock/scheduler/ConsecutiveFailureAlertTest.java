package kr.co.marketry.domain.stock.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ConsecutiveFailureAlertTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 23);

    @Test
    void 세_번째에_처음_알리고_그_뒤로는_열두_번마다_다시_알린다() {
        ConsecutiveFailureAlert alert = new ConsecutiveFailureAlert();
        List<Integer> alerted = new ArrayList<>();
        for (int failure = 1; failure <= 30; failure++) {
            if (alert.record()) {
                alerted.add(failure);
            }
        }

        assertThat(alerted).containsExactly(3, 15, 27);
        assertThat(alert.getCount()).isEqualTo(30);
    }

    @Test
    void 성공하면_처음부터_다시_센다() {
        ConsecutiveFailureAlert alert = new ConsecutiveFailureAlert();
        alert.record();
        alert.record();
        alert.reset();

        assertThat(alert.record()).isFalse();
        assertThat(alert.getCount()).isEqualTo(1);
    }

    @Test
    void 날짜를_주면_날이_바뀔_때_다시_센다() {
        ConsecutiveFailureAlert alert = new ConsecutiveFailureAlert();
        alert.record(DAY);
        alert.record(DAY);

        assertThat(alert.record(DAY.plusDays(1))).isFalse();
        assertThat(alert.record(DAY.plusDays(1))).isFalse();
        assertThat(alert.record(DAY.plusDays(1))).isTrue();
    }
}
