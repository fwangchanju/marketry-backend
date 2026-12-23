package kr.co.marketry.domain.view.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record HeatmapItem(
        String stockCode,
        // 항상 실제 종목명(alias 치환 없음) — 관리 화면(StockSectorListItem)의 stockName/alias와
        // 동일한 관례. 박스 라벨처럼 alias를 우선해야 하는 표시는 프론트에서 "alias ?? stockName"으로 계산한다.
        String stockName,
        // 배정된 약칭. 없으면 null(빈 문자열 아님) — 내 기준·MARKETRY 히트맵에서만 값이 있을 수 있고, 거래소 히트맵은 항상 null.
        String alias,
        BigDecimal currentPrice,
        BigDecimal lastPrice,
        // 박스 크기·그룹 순서·가중 평균·시가총액 구간을 정하는 기준 시가총액 — 전일 종가 × 상장 주식 수.
        // 장중에 가격이 움직여도 박스 크기와 구간이 흔들리지 않게 한다.
        BigDecimal totalMarketValue,
        String marketValueTier,
        BigDecimal changeRate,
        LocalDateTime snapshotTime,
        // 종목 팝업에 보여 주는 지금 시가총액 — 현재가 × 상장 주식 수.
        BigDecimal currentMarketValue) {}
