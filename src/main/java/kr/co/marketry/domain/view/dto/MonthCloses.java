package kr.co.marketry.domain.view.dto;

import java.util.List;

/**
 * 한국 CALENDAR·TREND의 한 달. 날짜마다 지도를 통째로 받으면 분류와 종목 이름이 날마다 되풀이돼 무거워서, 분류는 한 번만 담고 종목마다 날짜별 값만
 * 줄지어 담는다. 종목 값의 순서는 days와 같다.
 */
public record MonthCloses(List<HeatmapSnapshotDay> days, List<MonthCloseSector> sectors) {}
