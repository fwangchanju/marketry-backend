package kr.co.marketry.domain.stock.scheduler;

import java.util.List;
import java.util.concurrent.TimeUnit;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.EscalateException;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.stock.collector.MarketEventCollector;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 일정을 하루 한 번 받고, 못 받은 종류만 두 번 더 받는다. 한국 시간표 수집(06:00·05·15)과 겹치지 않게 했다. */
@Component
@RequiredArgsConstructor
public class MarketEventScheduler {
    private static final String ALERT_SOURCE = "일정 수집";

    private final MarketEventCollector collector;
    private final EscalationPublisher escalationPublisher;
    private List<MarketEventKind> failed = List.of();

    // 받은 것은 메모리에만 있어 서버가 켜질 때도 한 번 받는다.
    @Scheduled(initialDelay = 1, timeUnit = TimeUnit.MINUTES)
    @Scheduled(cron = "0 20 6 * * *", zone = "Asia/Seoul")
    public synchronized void collect() {
        failed = collector.collect(MarketEventCollector.COLLECTED_KINDS);
    }

    @Scheduled(cron = "0 35 6 * * *", zone = "Asia/Seoul")
    public synchronized void retry() {
        failed = collector.collect(failed);
    }

    @Scheduled(cron = "0 50 6 * * *", zone = "Asia/Seoul")
    public synchronized void retryLast() {
        retry();
        if (failed.isEmpty() == false) {
            escalationPublisher.report(
                    ALERT_SOURCE, new EscalateException(ErrorCode.MARKET_EVENT_COLLECT_FAILED, failed));
        }
    }
}
