package kr.co.marketry.domain.notification.schedule;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class IndexReviewReminderScheduleTest {

    @Test
    void messagesFor_SP500은_정기_변경_달의_셋째_금요일에만_알린다() {
        assertThat(IndexReviewReminderSchedule.messagesFor(LocalDate.of(2026, 12, 18)))
                .singleElement()
                .asString()
                .contains("S&amp;P 500");
        assertThat(IndexReviewReminderSchedule.messagesFor(LocalDate.of(2026, 12, 11)))
                .isEmpty();
        assertThat(IndexReviewReminderSchedule.messagesFor(LocalDate.of(2026, 11, 20)))
                .isEmpty();
    }

    @Test
    void messagesFor_닛케이는_3월_9월_마지막_금요일에만_알린다() {
        assertThat(IndexReviewReminderSchedule.messagesFor(LocalDate.of(2026, 9, 25)))
                .singleElement()
                .asString()
                .contains("닛케이 225");
        assertThat(IndexReviewReminderSchedule.messagesFor(LocalDate.of(2026, 6, 26)))
                .isEmpty();
    }

    @Test
    void messagesFor_3월_셋째_금요일과_마지막_금요일은_따로_알린다() {
        assertThat(IndexReviewReminderSchedule.messagesFor(LocalDate.of(2026, 3, 20)))
                .hasSize(1);
        assertThat(IndexReviewReminderSchedule.messagesFor(LocalDate.of(2026, 3, 27)))
                .singleElement()
                .asString()
                .contains("닛케이 225");
    }
}
