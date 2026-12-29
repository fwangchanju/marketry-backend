package kr.co.marketry.domain.stock.scheduler;

import java.time.LocalDateTime;
import java.time.LocalTime;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.EscalateException;
import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.stock.collector.TaiwanIntradayCollector;
import kr.co.marketry.domain.stock.service.TaiwanHistoryBackfillService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 대만 종목의 장중 5분 시세 수집: 월~금 10:20~15:05(한국 시각), 5분 간격. 장은 10:00~14:30이고 시세가 약 20분 늦게 온다. 거래소 종가 수집이
 * 시작하는 15:20 전에 끝낸다. 같은 야후를 쓰는 일본 종목(3분·8분)과 가권 지수(2분·7분)를 피해 0분·5분에 받는다.
 */
@Slf4j
@Component
public class TaiwanIntradayScheduler {
    private static final LocalTime COLLECT_FROM = LocalTime.of(10, 20);
    private static final LocalTime COLLECT_UNTIL = LocalTime.of(15, 6);

    private final TaiwanIntradayCollector collector;
    private final TaiwanHistoryBackfillService backfillService;
    private final EscalationPublisher escalationPublisher;
    private final boolean collectEnabled;
    private final ConsecutiveFailureAlert failures = new ConsecutiveFailureAlert();

    public TaiwanIntradayScheduler(
            TaiwanIntradayCollector collector,
            TaiwanHistoryBackfillService backfillService,
            EscalationPublisher escalationPublisher,
            @Value("${taiwan-quote.enabled:false}") boolean collectEnabled) {
        this.collector = collector;
        this.backfillService = backfillService;
        this.escalationPublisher = escalationPublisher;
        this.collectEnabled = collectEnabled;
    }

    @Scheduled(cron = "${taiwan-intraday.cron:0 0/5 10-15 * * MON-FRI}", zone = "Asia/Seoul")
    public synchronized void collect() {
        collect(KstClock.now());
    }

    void collect(LocalDateTime now) {
        LocalTime clock = now.toLocalTime();
        if (collectEnabled == false
                || clock.isBefore(COLLECT_FROM)
                || clock.isAfter(COLLECT_UNTIL)
                || backfillService.status().running()) {
            return;
        }
        try {
            TaiwanIntradayCollector.Result result =
                    collector.collect(now.atZone(Zone.KST.zoneId()).toInstant());
            failures.reset();
            log.info(
                    "[대만장중] 시각={}, 칸={}, 응답={}/{}, 저장 안 한 이유={}",
                    result.snapshotTime(),
                    result.savedSlots(),
                    result.successCount(),
                    result.totalCount(),
                    result.reason());
        } catch (RuntimeException failure) {
            log.warn("[대만장중] 수집 실패", failure);
            alert(now, failure);
        }
    }

    // 알림 실패는 수집을 막지 않는다.
    private void alert(LocalDateTime now, RuntimeException cause) {
        if (failures.record(now.toLocalDate()) == false) {
            return;
        }
        try {
            escalationPublisher.report("대만 장중", new EscalateException(ErrorCode.TAIWAN_QUOTE_COLLECT_FAILED, cause));
        } catch (RuntimeException alertFailure) {
            log.warn("[대만장중] 알림 발송 실패", alertFailure);
        }
    }
}
