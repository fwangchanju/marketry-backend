package kr.co.marketry.domain.stock.controller;

import java.time.LocalDate;
import kr.co.marketry.domain.stock.collector.UsaCloseReconciler;
import kr.co.marketry.domain.stock.collector.UsaCloseReconciler.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 지난 날짜의 미국 종가 확인을 관리자가 다시 돌린다. 매일 도는 확인은 그날만 보므로, 그날 끝내 채우지 못한 종목(2026-11-27 HUBB)을
 * 나중에 채울 때 쓴다. 확인이 안 된 종목과 빠진 종목만 야후 일봉으로 채우고, 이미 확인된 종목은 건드리지 않는다.
 */
@RestController
@RequestMapping("/api/admin/close-reconcile")
@RequiredArgsConstructor
public class AdminCloseReconcileController {
    private final UsaCloseReconciler usaReconciler;

    @PostMapping("/usa")
    public Result reconcileUsa(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return usaReconciler.reconcile(date);
    }
}
