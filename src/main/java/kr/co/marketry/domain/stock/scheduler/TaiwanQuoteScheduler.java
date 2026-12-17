package kr.co.marketry.domain.stock.scheduler;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.EscalateException;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.notification.schedule.TelegramSendSchedule;
import kr.co.marketry.domain.notification.service.MapReportSender.CloseMap;
import kr.co.marketry.domain.notification.service.TelegramReportDispatcher;
import kr.co.marketry.domain.stock.collector.TaiwanQuoteCollector;
import kr.co.marketry.domain.stock.service.TaiwanHistoryBackfillService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 대만 종가 수집: 월~금 15:20~22:50(한국 시각), 10분 간격으로 시도하고 하루에 한 번 저장한다. 장은 14:30에 끝나고 거래소 자료는 그 뒤에
 * 올라온다. 못 받은 날이 있으면 다음 회차에 이어서 받는다. 과거 시세를 한 번도 받지 않았으면 아무것도 하지 않는다.
 * 종가를 저장한 회차에서 바로 대만 지도를 텔레그램으로 한 번 보낸다(관리자 메시지 페이지의 발송 스위치가 꺼져 있으면 보내지 않는다).
 */
@Slf4j
@Component
public class TaiwanQuoteScheduler {
    // 12/17 측정에서 상장 종목은 14:50, 장외 종목은 15:10에 올라왔다. 장외까지 받도록 15:20부터 시도한다.
    private static final LocalTime COLLECT_FROM = LocalTime.of(15, 20);
    // 자료가 올라오는 시각이 날마다 달라 이 시각부터만 알린다.
    private static final LocalTime ALERT_FROM = LocalTime.of(18, 30);
    private static final String ALERT_SOURCE = "대만";

    private final TaiwanQuoteCollector collector;
    private final TaiwanHistoryBackfillService backfillService;
    private final EscalationPublisher escalationPublisher;
    private final TelegramReportDispatcher telegramReportDispatcher;
    private final TelegramSendSchedule telegramSendSchedule;
    private final boolean collectEnabled;
    private LocalDate alertedDate;

    public TaiwanQuoteScheduler(
            TaiwanQuoteCollector collector,
            TaiwanHistoryBackfillService backfillService,
            EscalationPublisher escalationPublisher,
            TelegramReportDispatcher telegramReportDispatcher,
            TelegramSendSchedule telegramSendSchedule,
            @Value("${taiwan-quote.enabled:false}") boolean collectEnabled) {
        this.collector = collector;
        this.backfillService = backfillService;
        this.escalationPublisher = escalationPublisher;
        this.telegramReportDispatcher = telegramReportDispatcher;
        this.telegramSendSchedule = telegramSendSchedule;
        this.collectEnabled = collectEnabled;
    }

    @Scheduled(cron = "${taiwan-quote.cron:0 0/10 15-22 * * MON-FRI}", zone = "Asia/Seoul")
    public void collect() {
        collect(KstClock.now());
    }

    void collect(LocalDateTime now) {
        // 과거 받기가 도는 동안(실패 뒤 쉬는 시간 포함)에는 끼어들지 않는다. 끝나면 다음 회차가 이어 받는다.
        if (collectEnabled == false
                || now.toLocalTime().isBefore(COLLECT_FROM)
                || backfillService.status().running()) {
            return;
        }
        try {
            TaiwanQuoteCollector.Result result = collector.collectNew();
            log.info("[대만시세] 저장={}, {}", result.savedDays(), result.reason());
            if (result.waiting()) {
                alert(now, new IllegalStateException(result.reason()));
            } else if (result.savedDays().isEmpty() == false) {
                // 밀린 날을 여러 날 저장해도 지도는 가장 최근 종가로 한 장만 보낸다. 더 새 거래일을 기다리는 중이면 그날 저장 때 보낸다.
                sendMap();
            }
        } catch (RuntimeException failure) {
            log.warn("[대만시세] 수집 실패", failure);
            alert(now, failure);
        }
    }

    // 발송 실패는 발송기가 알린다. 여기서는 예상하지 못한 예외가 수집 실패로 기록되지 않게만 막는다.
    private void sendMap() {
        try {
            if (telegramSendSchedule.sendEnabled(Country.TW)) {
                telegramReportDispatcher.sendClose(CloseMap.TAIWAN);
            }
        } catch (RuntimeException failure) {
            log.warn("[대만시세] 대만 지도 발송 실패", failure);
        }
    }

    // 하루에 한 번만 알린다. 알림 실패는 수집을 막지 않는다.
    private void alert(LocalDateTime now, RuntimeException cause) {
        if (now.toLocalTime().isBefore(ALERT_FROM) || now.toLocalDate().equals(alertedDate)) {
            return;
        }
        alertedDate = now.toLocalDate();
        try {
            escalationPublisher.report(
                    ALERT_SOURCE, new EscalateException(ErrorCode.TAIWAN_QUOTE_COLLECT_FAILED, cause));
        } catch (RuntimeException alertFailure) {
            log.warn("[대만시세] 알림 발송 실패", alertFailure);
        }
    }
}
