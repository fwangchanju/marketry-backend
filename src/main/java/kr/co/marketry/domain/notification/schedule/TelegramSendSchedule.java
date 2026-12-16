package kr.co.marketry.domain.notification.schedule;

import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.LocalDateTime;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.notification.dto.TelegramSendPlan;
import kr.co.marketry.domain.notification.properties.TelegramProperties;
import kr.co.marketry.domain.notification.service.TelegramSendSettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 텔레그램 리포트 발송 시각 판정 — "지금 발송할 때인가"를 답한다. collect.* 두 값은 수집 격자에 맞추기
 * 위한 제약일 뿐이라 CollectionScheduler와는 별개로 각자 주입받는다. 스프링 없이 단위 테스트할 수 있게
 * 실제 판정 로직은 인자를 그대로 받는 static 메서드로 뺐다.
 */
@Component
@RequiredArgsConstructor
public class TelegramSendSchedule {

    private final TelegramProperties telegramProperties;
    private final TelegramSendSettingService telegramSendSettingService;

    @Value("${collect.start-hour}")
    private int startHour;

    @Value("${collect.end-hour}")
    private int endHour;

    // 일본 발송 격자의 시작 시(일본 장 개장 09:00). 국내 시작 시와 따로 둔다.
    @Value("${telegram.japan-send-start-hour:9}")
    private int japanStartHour;

    @Value("${collect.interval-minutes}")
    private int collectIntervalMinutes;

    @PostConstruct
    void validateConfiguration() {
        validate(
                telegramProperties.sendMinute(),
                telegramProperties.sendIntervalMinutes(),
                telegramProperties.beforeMinutes(),
                collectIntervalMinutes);
    }

    /**
     * 지금 섹터 리포트를 보낼 때인가. 기준점(그날 startHour:sendMinute)부터 경과분이
     * send-interval-minutes의 배수인 tick에서만 보낸다. shouldCollect가 꺼진 뒤에는 그 경과분 계산이
     * 더 이상 의미가 없으므로(장중 수집이 멈춘 뒤라 데이터가 안 바뀜), endHour:sendMinute 정각 한
     * 번만 그날의 마지막 발송으로 고정한다 — 그 시각이 우연히 격자에 걸리는지 여부와 무관하게 항상
     * 정확히 한 번만 나가게 하기 위해서다.
     */
    public boolean due(LocalDateTime now, boolean shouldCollect) {
        TelegramSendPlan plan = telegramSendSettingService.current();
        return due(now, shouldCollect, startHour, endHour, plan.sendMinute(), plan.sendIntervalMinutes());
    }

    /**
     * 지금 일본 지도를 보낼 때인가. 국내 수집·발송과 무관하게 같은 발송 격자(그날 startHour:sendMinute부터
     * send-interval-minutes 간격)를 쓴다. 국내가 지연 개장하는 날(수능일 등)처럼 국내 발송이 없는 시각에도
     * 일본장은 평소대로 열리므로, 일본 지도가 국내 발송에 얹혀 막히지 않게 따로 판정한다.
     * 새 일본 시세가 있는지와 오늘 날짜인지는 발송기가 확인한다.
     */
    public boolean japanDue(LocalDateTime now) {
        TelegramSendPlan plan = telegramSendSettingService.current();
        return japanDue(now, japanStartHour, plan.sendMinute(), plan.sendIntervalMinutes());
    }

    /** 관리자 메시지 페이지의 발송 스위치. 전체나 그 나라가 꺼져 있으면 정기 리포트를 보내지 않는다(수집 실패 알림은 따로 간다). */
    public boolean sendEnabled(Country country) {
        return telegramSendSettingService.current().sends(country);
    }

    static boolean due(
            LocalDateTime now,
            boolean shouldCollect,
            int startHour,
            int endHour,
            int sendMinute,
            int sendIntervalMinutes) {
        if (shouldCollect) {
            LocalDateTime baseTime = now.toLocalDate().atTime(startHour, sendMinute);
            long elapsedMinutes = Duration.between(baseTime, now).toMinutes();
            if (elapsedMinutes < 0) {
                return false;
            }
            return elapsedMinutes % sendIntervalMinutes == 0;
        }

        return now.getHour() == endHour && now.getMinute() == sendMinute;
    }

    static boolean japanDue(LocalDateTime now, int startHour, int sendMinute, int sendIntervalMinutes) {
        LocalDateTime baseTime = now.toLocalDate().atTime(startHour, sendMinute);
        long elapsedMinutes = Duration.between(baseTime, now).toMinutes();
        return elapsedMinutes >= 0 && elapsedMinutes % sendIntervalMinutes == 0;
    }

    // 기동 실패 자체가 신호라 EscalateException을 쓰지 않는다 — @PostConstruct에서 던지면
    // EscalationPublisher를 거치지 않아 텔레그램 알림이 가지 않는데, EscalateException의 javadoc은
    // "발생 즉시 개발자에게 텔레그램 알림을 발송하는 예외"라 실제와 다르게 읽힌다.
    //
    // send-minute이 0이면 마감 조건(shouldCollect가 꺼지고 endHour:sendMinute)이 절대 성립하지 않는다
    // — shouldCollect는 "시각 <= endHour:00"까지 true라서 20:00 정각엔 아직 꺼지지 않는다.
    public static void validate(
            int sendMinute, int sendIntervalMinutes, int beforeMinutes, int collectIntervalMinutes) {
        if (sendMinute <= 0) {
            throw new IllegalStateException("telegram.send-minute은 0보다 커야 함: " + sendMinute);
        }
        if (sendIntervalMinutes <= 0) {
            throw new IllegalStateException("telegram.send-interval-minutes는 0보다 커야 함: " + sendIntervalMinutes);
        }
        if (beforeMinutes <= 0) {
            throw new IllegalStateException("telegram.before-minutes는 0보다 커야 함: " + beforeMinutes);
        }
        if (sendMinute % collectIntervalMinutes != 0) {
            throw new IllegalStateException("telegram.send-minute(%d)이 collect.interval-minutes(%d)의 배수가 아님"
                    .formatted(sendMinute, collectIntervalMinutes));
        }
        if (sendIntervalMinutes % collectIntervalMinutes != 0) {
            throw new IllegalStateException("telegram.send-interval-minutes(%d)이 collect.interval-minutes(%d)의 배수가 아님"
                    .formatted(sendIntervalMinutes, collectIntervalMinutes));
        }
        if (beforeMinutes % collectIntervalMinutes != 0) {
            throw new IllegalStateException("telegram.before-minutes(%d)가 collect.interval-minutes(%d)의 배수가 아님"
                    .formatted(beforeMinutes, collectIntervalMinutes));
        }
    }
}
