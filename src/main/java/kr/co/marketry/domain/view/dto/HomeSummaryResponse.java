package kr.co.marketry.domain.view.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;

/** HOME의 국가 칸들. 순서는 한국·일본·미국·대만이다. */
public record HomeSummaryResponse(List<HomeMarket> markets) {

    /** snapshotTime은 그 국가의 현지 시각이다. monthLeader는 그 달에 오른 그룹이 없으면 null이다. */
    public record HomeMarket(
            ClassificationMarket market,
            LocalDateTime snapshotTime,
            List<HomeIndex> indexes,
            List<HomeGroup> groups,
            List<HomeStock> risers,
            List<HomeStock> fallers,
            MonthLeader monthLeader) {
        public static HomeMarket empty(ClassificationMarket market) {
            return new HomeMarket(market, null, List.of(), List.of(), List.of(), List.of(), null);
        }
    }

    /** changeRate가 null이면 지수가 움직이지 않는 프리마켓이거나 값이 없는 것이다. */
    public record HomeIndex(String name, BigDecimal changeRate) {}

    /** 대분류 하나. marketValue는 지도의 박스 크기와 같은 전일 종가 기준 시가총액이다. */
    public record HomeGroup(String name, BigDecimal changeRate, BigDecimal marketValue) {}

    public record HomeStock(String code, String name, BigDecimal changeRate) {}

    /** CALENDAR 월간 랭킹의 상승 1위. month는 yyyy-MM이다. */
    public record MonthLeader(String month, String name, BigDecimal changeRate) {}
}
