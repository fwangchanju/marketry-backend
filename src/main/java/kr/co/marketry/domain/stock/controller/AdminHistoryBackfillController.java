package kr.co.marketry.domain.stock.controller;

import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.stock.service.HistoryBackfillService;
import kr.co.marketry.domain.stock.service.HistoryBackfillService.Status;
import kr.co.marketry.domain.stock.service.IndexOpeningRepairService;
import kr.co.marketry.domain.stock.service.IndexOpeningRepairService.OpeningChange;
import kr.co.marketry.domain.stock.service.JapanHistoryBackfillService;
import kr.co.marketry.domain.stock.service.OverseasBackfillStatus;
import kr.co.marketry.domain.stock.service.TaiwanHistoryBackfillService;
import kr.co.marketry.domain.stock.service.UsaHistoryBackfillService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/history-backfill")
@RequiredArgsConstructor
public class AdminHistoryBackfillController {
    private final HistoryBackfillService service;
    private final JapanHistoryBackfillService japanService;
    private final UsaHistoryBackfillService usaService;
    private final TaiwanHistoryBackfillService taiwanService;
    private final IndexOpeningRepairService indexOpeningService;

    @GetMapping
    public Status status() {
        return service.status();
    }

    @GetMapping("/japan")
    public OverseasBackfillStatus japanStatus() {
        return japanService.status();
    }

    @PostMapping("/japan")
    public OverseasBackfillStatus startJapan(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "false") boolean onlyNew) {
        if (onlyNew) {
            return japanService.startNew(from, to);
        }
        return japanService.start(from, to);
    }

    @GetMapping("/usa")
    public OverseasBackfillStatus usaStatus() {
        return usaService.status();
    }

    @PostMapping("/usa")
    public OverseasBackfillStatus startUsa(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String symbol,
            @RequestParam(defaultValue = "false") boolean onlyNew) {
        if (onlyNew) {
            return usaService.startNew(from, to);
        }
        if (symbol == null) {
            return usaService.start(from, to);
        }
        return usaService.startSymbol(from, to, symbol);
    }

    @GetMapping("/taiwan")
    public TaiwanHistoryBackfillService.Status taiwanStatus() {
        return taiwanService.status();
    }

    @PostMapping("/taiwan")
    public TaiwanHistoryBackfillService.Status startTaiwan(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return taiwanService.start(from, to);
    }

    /** 바꿀 칸과 바꾸기 전 값을 보여 주기만 한다. */
    @GetMapping("/index-opening")
    public List<OpeningChange> previewIndexOpening(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return indexOpeningService.preview(from, to);
    }

    @PostMapping("/index-opening")
    public List<OpeningChange> repairIndexOpening(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return indexOpeningService.repair(from, to);
    }

    @PostMapping("/{job}")
    public Status start(
            @PathVariable String job,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.start(job, from, to);
    }
}
