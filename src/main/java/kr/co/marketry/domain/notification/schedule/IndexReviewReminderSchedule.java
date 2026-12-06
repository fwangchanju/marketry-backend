package kr.co.marketry.domain.notification.schedule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.notification.client.TelegramClient;
import kr.co.marketry.domain.notification.properties.TelegramProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 일본·미국 지수 정기 변경일에 개발자 텔레그램으로 종목 목록 갱신을 알린다(2026-12-06 사용자 결정 — 정기 변경만 반자동으로 챙긴다).
 * 목록 파일(usa-constituents.csv·japan-constituents.txt)을 고쳐 배포하면 서버가 켜질 때 편입 종목을 신규 편입 업종에 넣는다.
 *
 * <p>S&amp;P 500은 3·6·9·12월 셋째 금요일 장 마감 뒤 반영되고, 닛케이 225는 4·10월 첫 거래일에 반영된다. 닛케이는 반영 직전인
 * 3·9월 마지막 금요일에 알린다. 수시 변경(인수·상장 폐지)은 알리지 않는다.
 */
@Slf4j
@Component
@Profile("prod")
@RequiredArgsConstructor
public class IndexReviewReminderSchedule {
    private static final Set<Month> SP500_MONTHS = Set.of(Month.MARCH, Month.JUNE, Month.SEPTEMBER, Month.DECEMBER);
    private static final Set<Month> NIKKEI_MONTHS = Set.of(Month.MARCH, Month.SEPTEMBER);

    private final TelegramClient telegramClient;
    private final TelegramProperties properties;

    @Scheduled(cron = "0 0 9 * * FRI", zone = "Asia/Seoul")
    public void remind() {
        List<String> messages = messagesFor(LocalDate.now(Zone.KST.zoneId()));
        for (String chatId : properties.developerChatIds()) {
            for (String message : messages) {
                try {
                    telegramClient.sendMessage(chatId, message);
                } catch (RuntimeException failure) {
                    log.error("[지수 정기 변경 알림 실패] | {}", failure.getClass().getSimpleName());
                }
            }
        }
    }

    static List<String> messagesFor(LocalDate today) {
        List<String> messages = new ArrayList<>();
        if (SP500_MONTHS.contains(today.getMonth())
                && today.equals(today.with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.FRIDAY)))) {
            messages.add(
                    "[지수 정기 변경] S&amp;P 500 — 오늘 장 마감 뒤 반영됩니다.\n" + "발표된 편입·편출을 확인해 usa-constituents.csv를 고쳐 배포해 주세요.");
        }
        if (NIKKEI_MONTHS.contains(today.getMonth())
                && today.equals(today.with(TemporalAdjusters.lastInMonth(DayOfWeek.FRIDAY)))) {
            messages.add(
                    "[지수 정기 변경] 닛케이 225 — 다음 달 첫 거래일에 반영됩니다.\n" + "발표된 편입·편출을 확인해 japan-constituents.txt를 고쳐 배포해 주세요.");
        }
        return messages;
    }
}
