package kr.co.marketry.domain.stock.service;

import java.time.LocalDate;

/** 일본과 미국의 과거 데이터 받기 진행 상태. 관리자 주소가 그대로 돌려준다. */
public record OverseasBackfillStatus(
        boolean running,
        LocalDate from,
        LocalDate to,
        int total,
        int done,
        int skipped,
        int failed,
        long savedRows,
        String currentItem,
        String stopReason) {}
