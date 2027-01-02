package kr.co.marketry.domain.view.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.stock.enums.OvernightIndicator;

/** HOME의 국가 칸들과 간밤 해외 지표. 국가 순서는 한국·일본·미국·대만이다. */
public record HomeSummaryResponse(List<HomeMarket> markets, List<HomeIndicator> overnightIndicators) {

    /**
     * snapshotTime은 그 국가의 현지 시각이다. monthLeader는 그 달에 오른 그룹이 없으면 null이다.
     *
     * <p>risers와 fallers는 옛 HOME 화면만 쓴다. 새 화면이 배포되기 전까지 첫 화면이 깨지지 않게 남겨 둔 값이다.
     */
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

    /**
     * 대분류 하나. marketValue는 전일 종가 기준 시가총액이고, boxSize는 MAP의 박스 크기 설정을 반영한 지도 면적의 비율이다. leadingStock은 GRAPH처럼 오른
     * 그룹이면 가장 많이 오른 종목, 내린 그룹이면 가장 많이 내린 종목이다. link는 DEFAULT에 저장한 MAP 링크의 번호이고 없으면 null이다.
     */
    public record HomeGroup(
            String name,
            BigDecimal changeRate,
            BigDecimal marketValue,
            double boxSize,
            HomeStock leadingStock,
            Integer link) {
        public HomeGroup withLink(Integer link) {
            return new HomeGroup(name, changeRate, marketValue, boxSize, leadingStock, link);
        }
    }

    public record HomeStock(String code, String name, BigDecimal changeRate) {}

    /** 전일 대비 등락률. 20시 대비는 관리자만 보는 TONIGHT의 값이라 넣지 않는다. */
    public record HomeIndicator(OvernightIndicator code, BigDecimal changeRate) {}

    /** CALENDAR 월간 랭킹의 상승 1위. month는 yyyy-MM이다. */
    public record MonthLeader(String month, String name, BigDecimal changeRate) {}
}
