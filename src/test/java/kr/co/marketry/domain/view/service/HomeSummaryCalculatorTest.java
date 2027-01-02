package kr.co.marketry.domain.view.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeGroup;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeStock;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.MonthLeader;
import kr.co.marketry.domain.view.enums.AverageMode;
import kr.co.marketry.domain.view.service.HomeSummaryCalculator.RatedStock;
import kr.co.marketry.domain.view.service.HomeSummaryCalculator.ValueRange;
import org.junit.jupiter.api.Test;

class HomeSummaryCalculatorTest {
    private static final YearMonth MONTH = YearMonth.of(2026, 12);

    @Test
    void 시총_가중은_시가총액이_큰_종목을_더_반영하고_동일_가중은_똑같이_센다() {
        Map<String, List<RatedStock>> stocks = Map.of("반도체", List.of(stock("A", "4", 300), stock("B", "0", 100)));

        assertThat(rateOf(stocks, AverageMode.WEIGHTED)).isEqualByComparingTo("3");
        assertThat(rateOf(stocks, AverageMode.SIMPLE)).isEqualByComparingTo("2");
    }

    @Test
    void 범위_안에_종목이_없는_그룹은_빼고_시가총액이_큰_순서로_놓는다() {
        Map<String, List<RatedStock>> stocks = Map.of(
                "작음", List.of(stock("A", "1", 10)),
                "중간", List.of(stock("B", "1", 100), stock("C", "9", 10)),
                "큼", List.of(stock("D", "1", 200)));

        List<HomeGroup> groups = HomeSummaryCalculator.createGroups(
                stocks, new ValueRange(BigDecimal.valueOf(100), null), AverageMode.WEIGHTED, 100);

        assertThat(groups).extracting(HomeGroup::name).containsExactly("큼", "중간");
        assertThat(groups.get(1).changeRate()).isEqualByComparingTo("1");
    }

    @Test
    void 박스_크기는_범위_안_종목마다_시가총액을_비율만큼_눌러_더한다() {
        Map<String, List<RatedStock>> stocks =
                Map.of("반도체", List.of(stock("A", "1", 400), stock("B", "1", 100), stock("C", "1", 9)));
        ValueRange range = new ValueRange(BigDecimal.valueOf(100), null);

        assertThat(boxSizeOf(stocks, range, 50)).isEqualTo(30);
        assertThat(boxSizeOf(stocks, range, 100)).isEqualTo(500);
        assertThat(boxSizeOf(stocks, range, 0)).isEqualTo(2);
    }

    @Test
    void 그룹의_대표_종목은_오른_그룹이면_가장_오른_종목이고_내린_그룹이면_가장_내린_종목이다() {
        assertThat(leadingCodeOf(stock("A", "5", 100), stock("B", "-2", 100), stock("C", "9", 1)))
                .isEqualTo("C");
        assertThat(leadingCodeOf(stock("A", "-5", 100), stock("B", "2", 100), stock("C", "-9", 1)))
                .isEqualTo("C");
        assertThat(leadingCodeOf(stock("A", "-0.04", 100), stock("B", "0", 1))).isEqualTo("B");
    }

    @Test
    void 대표_종목은_시가총액_상위_30개_안에서_오른_것과_내린_것을_세_개씩_고른다() {
        List<RatedStock> large = IntStream.rangeClosed(1, 30)
                .mapToObj(index -> stock("L" + index, String.valueOf(index - 15), 1000 - index))
                .toList();
        Map<String, List<RatedStock>> stocks = Map.of("큼", large, "작음", List.of(stock("S", "30", 1)));

        assertThat(HomeSummaryCalculator.findRisers(stocks, ValueRange.ALL))
                .extracting(HomeStock::code)
                .containsExactly("L30", "L29", "L28");
        assertThat(HomeSummaryCalculator.findFallers(stocks, ValueRange.ALL))
                .extracting(HomeStock::code)
                .containsExactly("L1", "L2", "L3");
    }

    @Test
    void 움직이지_않은_종목은_오른_쪽에도_내린_쪽에도_넣지_않는다() {
        Map<String, List<RatedStock>> stocks = Map.of("반도체", List.of(stock("A", "0", 100)));

        assertThat(HomeSummaryCalculator.findRisers(stocks, ValueRange.ALL)).isEmpty();
        assertThat(HomeSummaryCalculator.findFallers(stocks, ValueRange.ALL)).isEmpty();
    }

    @Test
    void 미분류처럼_업종이_아닌_그룹은_월간_순위에서_뺀다() {
        Map<String, List<RatedStock>> stocks =
                Map.of("미분류", List.of(stock("A", "9", 100)), "금융", List.of(stock("B", "1", 100)));

        assertThat(HomeSummaryCalculator.rateByGroup(stocks, ValueRange.ALL, AverageMode.WEIGHTED))
                .containsOnlyKeys("금융");
    }

    @Test
    void 월간_1위는_하루_등락률을_이어_붙여_정하고_하루라도_빠진_그룹은_뺀다() {
        MonthLeader leader = HomeSummaryCalculator.findMonthLeader(
                MONTH,
                List.of(
                        Map.of("금융", new BigDecimal("10"), "소재", new BigDecimal("50")),
                        Map.of("금융", new BigDecimal("10"))));

        assertThat(leader.name()).isEqualTo("금융");
        assertThat(leader.month()).isEqualTo("2026-12");
        assertThat(leader.changeRate()).isEqualByComparingTo("21");
    }

    @Test
    void 오른_그룹이_없으면_월간_1위도_없다() {
        assertThat(HomeSummaryCalculator.findMonthLeader(MONTH, List.of(Map.of("금융", new BigDecimal("0.04")))))
                .isNull();
        assertThat(HomeSummaryCalculator.findMonthLeader(MONTH, List.of())).isNull();
    }

    @Test
    void 해외_범위는_순위로_자르고_저장값이_없거나_옛_금액이면_200위까지다() {
        List<List<RatedStock>> stocks = List.of(IntStream.rangeClosed(1, 400)
                .mapToObj(rank -> stock("S" + rank, "1", 1000 - rank))
                .toList());

        assertThat(rangeOf(Map.of(), stocks).min()).isEqualByComparingTo("800");
        assertThat(rangeOf(Map.of("japan.tierRangeMinValue", 50_000_000_000L), stocks)
                        .min())
                .isEqualByComparingTo("800");
        assertThat(rangeOf(Map.of("japan.tierRangeMinValue", 500), stocks).min())
                .isEqualByComparingTo("0");
        ValueRange skipped = rangeOf(Map.of("japan.tierRangeMinValue", 300, "japan.tierRangeMaxValue", 50), stocks);
        assertThat(skipped.min()).isEqualByComparingTo("700");
        assertThat(skipped.max()).isEqualByComparingTo("950");
    }

    @Test
    void 링크는_고정_이름표로_찾고_다른_국가의_링크는_쓰지_않는다() {
        HomeSummarySettings settings = HomeSummarySettings.from(
                Map.of("marketry", Map.of("japan.sectorTags", Map.of("key-a", 2, "key-gone", 1))));
        Map<String, String> stableKeys = Map.of("반도체", "key-a", "금융", "key-b");
        List<HomeGroup> groups = HomeSummaryCalculator.createGroups(
                Map.of("반도체", List.of(stock("A", "1", 200)), "금융", List.of(stock("B", "1", 100))),
                ValueRange.ALL,
                AverageMode.WEIGHTED,
                100);

        assertThat(HomeSummaryCalculator.addLinks(groups, settings.linkByGroup(ClassificationMarket.JAPAN, stableKeys)))
                .extracting(HomeGroup::link)
                .containsExactly(2, null);
        assertThat(settings.linkByGroup(ClassificationMarket.USA, stableKeys)).isEmpty();
    }

    private static double boxSizeOf(Map<String, List<RatedStock>> stocks, ValueRange range, int ratio) {
        return HomeSummaryCalculator.createGroups(stocks, range, AverageMode.WEIGHTED, ratio)
                .getFirst()
                .boxSize();
    }

    private static String leadingCodeOf(RatedStock... stocks) {
        return HomeSummaryCalculator.createGroups(
                        Map.of("반도체", List.of(stocks)), ValueRange.ALL, AverageMode.WEIGHTED, 100)
                .getFirst()
                .leadingStock()
                .code();
    }

    private static ValueRange rangeOf(Map<String, Object> marketry, List<List<RatedStock>> stocks) {
        return HomeSummarySettings.from(Map.of("marketry", marketry)).overseasRange(ClassificationMarket.JAPAN, stocks);
    }

    private static BigDecimal rateOf(Map<String, List<RatedStock>> stocks, AverageMode mode) {
        return HomeSummaryCalculator.createGroups(stocks, ValueRange.ALL, mode, 100)
                .getFirst()
                .changeRate();
    }

    private static RatedStock stock(String code, String changeRate, long marketValue) {
        return new RatedStock(code, code, new BigDecimal(changeRate), BigDecimal.valueOf(marketValue));
    }
}
