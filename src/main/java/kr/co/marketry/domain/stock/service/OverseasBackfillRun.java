package kr.co.marketry.domain.stock.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import kr.co.marketry.domain.stock.entity.HistoryBackfillProgress;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import kr.co.marketry.domain.stock.repository.HistoryBackfillProgressRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 일본과 미국의 과거 데이터 받기가 같이 쓰는 진행 관리. 한 번에 하나만 돌고, 이미 받은 항목은 건너뛰며, 연속으로 실패하면 멈춘다.
 * 항목 하나를 실제로 받는 일은 각 서비스가 넘긴다.
 */
@Slf4j
@RequiredArgsConstructor
class OverseasBackfillRun {
    private static final int MAX_CONSECUTIVE_FAILURES = 20;

    private final String job;
    private final String label;
    private final HistoryBackfillProgressRepository progress;
    private final Clock clock;
    private final AtomicReference<OverseasBackfillStatus> status =
            new AtomicReference<>(new OverseasBackfillStatus(false, null, null, 0, 0, 0, 0, 0, null, null));

    OverseasBackfillStatus status() {
        return status.get();
    }

    /** 이미 돌고 있으면 새로 시작하지 않고 지금 상태를 돌려준다. */
    OverseasBackfillStatus start(LocalDate from, LocalDate to, String threadName, Runnable work) {
        OverseasBackfillStatus starting = new OverseasBackfillStatus(true, from, to, 0, 0, 0, 0, 0, null, null);
        OverseasBackfillStatus previous = status.getAndUpdate(current -> current.running() ? current : starting);
        if (previous.running()) {
            return previous;
        }
        Thread worker = new Thread(work, threadName);
        worker.setDaemon(true);
        worker.start();
        return starting;
    }

    void run(LocalDate from, LocalDate to, List<String> items, ItemBackfill backfill) {
        String key = job + ":" + from;
        int done = 0;
        int skipped = 0;
        int failed = 0;
        int consecutiveFailures = 0;
        long savedRows = 0;
        String stopReason = null;
        for (String item : items) {
            if (progress.existsById(new HistoryBackfillProgress.Id(key, item))) {
                skipped++;
                continue;
            }
            status.set(new OverseasBackfillStatus(
                    true, from, to, items.size(), done, skipped, failed, savedRows, item, null));
            try {
                int saved = backfill.save(item);
                progress.save(HistoryBackfillProgress.create(key, item, saved, from, LocalDateTime.now(clock)));
                savedRows += saved;
                done++;
                consecutiveFailures = 0;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                stopReason = "중단됨";
                break;
            } catch (RuntimeException e) {
                failed++;
                consecutiveFailures++;
                log.warn(
                        "[{} 과거 데이터 실패] | context : {}|{}|{}",
                        label,
                        item,
                        QuoteFetchException.reasonOf(e),
                        e.getMessage());
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                    stopReason = "연속 실패 " + consecutiveFailures + "회로 멈춤";
                    break;
                }
            }
        }
        log.info("[{} 과거 데이터 종료] | context : {}|{}|{}|{}|{}", label, done, skipped, failed, savedRows, stopReason);
        status.set(new OverseasBackfillStatus(
                false, from, to, items.size(), done, skipped, failed, savedRows, null, stopReason));
    }

    /** 항목(지수 또는 종목) 하나를 받아 저장하고 저장한 줄 수를 돌려준다. */
    @FunctionalInterface
    interface ItemBackfill {
        int save(String item) throws InterruptedException;
    }
}
