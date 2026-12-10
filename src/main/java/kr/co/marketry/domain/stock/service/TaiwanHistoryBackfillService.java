package kr.co.marketry.domain.stock.service;

import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.collector.TaiwanQuoteCollector;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 대만 과거 시세를 받는다. 관리자가 시작할 때만 돌고, 서버가 다시 켜져 끊기면 다시 시작했을 때 이어서 받는다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaiwanHistoryBackfillService {
    private static final int MAX_FAILURES_WITHOUT_PROGRESS = 5;
    private static final Duration RETRY_INTERVAL = Duration.ofMinutes(1);

    private final TaiwanQuoteCollector collector;
    private final AtomicReference<Status> status = new AtomicReference<>(new Status(false, null, null, 0, null, null));

    public Status status() {
        return status.get();
    }

    public Status start(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, "시작일이 종료일보다 늦습니다");
        }
        Status starting = new Status(true, from, to, 0, null, null);
        Status previous = status.getAndUpdate(current -> current.running() ? current : starting);
        if (previous.running()) {
            return previous;
        }
        Thread worker = new Thread(() -> run(from, to), "taiwan-history-backfill");
        worker.setDaemon(true);
        worker.start();
        return starting;
    }

    void run(LocalDate from, LocalDate to) {
        String stopReason = null;
        int failures = 0;
        while (true) {
            int savedBefore = status.get().savedDays();
            try {
                stopReason = collector
                        .collect(
                                from,
                                to,
                                day -> status.updateAndGet(
                                        current -> new Status(true, from, to, current.savedDays() + 1, day, null)))
                        .reason();
                // 매일 수집이 먼저 돌고 있으면 끝날 때까지 기다린다.
                if (TaiwanQuoteCollector.BUSY.equals(stopReason) == false || waitBeforeRetry() == false) {
                    break;
                }
            } catch (RuntimeException e) {
                log.warn("[대만 과거 시세 실패] | context : {}", e.getMessage(), e);
                failures = status.get().savedDays() > savedBefore ? 1 : failures + 1;
                stopReason = e.getMessage();
                if (failures >= MAX_FAILURES_WITHOUT_PROGRESS) {
                    break;
                }
                if (waitBeforeRetry() == false) {
                    break;
                }
            }
        }
        Status last = status.get();
        status.set(new Status(false, from, to, last.savedDays(), last.lastSavedDay(), stopReason));
        log.info("[대만 과거 시세 종료] | context : {}", status.get());
    }

    /** 중단 요청이 오면 false다. */
    private boolean waitBeforeRetry() {
        try {
            pause(RETRY_INTERVAL);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    void pause(Duration duration) throws InterruptedException {
        Thread.sleep(duration);
    }

    public record Status(
            boolean running, LocalDate from, LocalDate to, int savedDays, LocalDate lastSavedDay, String stopReason) {}
}
