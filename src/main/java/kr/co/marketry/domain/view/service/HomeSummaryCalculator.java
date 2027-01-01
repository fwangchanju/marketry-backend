package kr.co.marketry.domain.view.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import kr.co.marketry.domain.mine.enums.ProtectedGroup;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeGroup;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.HomeStock;
import kr.co.marketry.domain.view.dto.HomeSummaryResponse.MonthLeader;
import kr.co.marketry.domain.view.enums.AverageMode;

/** HOME 숫자의 계산식. 프론트의 groupAverage.ts(MAP·GRAPH)와 leadingGroups.ts(CALENDAR)와 같은 규칙이라 한쪽을 고치면 함께 고친다. */
final class HomeSummaryCalculator {
    private static final int RATE_SCALE = 6;
    private static final int LARGE_STOCK_COUNT = 30;
    private static final int LEADING_STOCK_COUNT = 3;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);
    // 화면에 0.0%로 적히는 값은 오른 것이 아니다.
    private static final BigDecimal MIN_SHOWN_RATE = new BigDecimal("0.05");

    private HomeSummaryCalculator() {}

    /** marketValue는 전일 종가 기준 시가총액이다. */
    record RatedStock(String code, String name, BigDecimal changeRate, BigDecimal marketValue) {}

    /** 시가총액 범위. max가 null이면 위로 제한이 없다. */
    record ValueRange(BigDecimal min, BigDecimal max) {
        static final ValueRange ALL = new ValueRange(BigDecimal.ZERO, null);

        boolean contains(RatedStock stock) {
            return stock.marketValue().compareTo(min) >= 0
                    && (max == null || stock.marketValue().compareTo(max) < 0);
        }
    }

    /** 범위 안에 종목이 없는 대분류는 지도처럼 뺀다. 시가총액이 큰 순서다. */
    static List<HomeGroup> createGroups(
            Map<String, List<RatedStock>> stocksByGroup, ValueRange range, AverageMode averageMode) {
        return stocksByGroup.entrySet().stream()
                .map(entry -> createGroup(entry.getKey(), entry.getValue(), range, averageMode))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(HomeGroup::marketValue).reversed())
                .toList();
    }

    private static HomeGroup createGroup(
            String name, List<RatedStock> stocks, ValueRange range, AverageMode averageMode) {
        List<RatedStock> ranged = stocks.stream().filter(range::contains).toList();
        BigDecimal marketValue = ranged.stream().map(RatedStock::marketValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (marketValue.signum() == 0) {
            return null;
        }
        BigDecimal changeRate =
                switch (averageMode) {
                    case WEIGHTED ->
                        ranged.stream()
                                .map(stock -> stock.changeRate().multiply(stock.marketValue()))
                                .reduce(BigDecimal.ZERO, BigDecimal::add)
                                .divide(marketValue, RATE_SCALE, RoundingMode.HALF_UP);
                    case SIMPLE ->
                        ranged.stream()
                                .map(RatedStock::changeRate)
                                .reduce(BigDecimal.ZERO, BigDecimal::add)
                                .divide(BigDecimal.valueOf(ranged.size()), RATE_SCALE, RoundingMode.HALF_UP);
                };
        return new HomeGroup(name, changeRate, marketValue);
    }

    /** 미분류처럼 업종이 아닌 그룹을 뺀 하루의 대분류 등락률. CALENDAR 한 칸의 순위와 같은 값이다. */
    static Map<String, BigDecimal> rateByGroup(
            Map<String, List<RatedStock>> stocksByGroup, ValueRange range, AverageMode averageMode) {
        return createGroups(stocksByGroup, range, averageMode).stream()
                .filter(group -> ProtectedGroup.isReservedName(group.name()) == false)
                .collect(Collectors.toMap(HomeGroup::name, HomeGroup::changeRate));
    }

    static List<HomeStock> findRisers(Map<String, List<RatedStock>> stocksByGroup, ValueRange range) {
        return findLeadingStocks(
                stocksByGroup,
                range,
                stock -> stock.changeRate().signum() > 0,
                Comparator.comparing(RatedStock::changeRate).reversed());
    }

    static List<HomeStock> findFallers(Map<String, List<RatedStock>> stocksByGroup, ValueRange range) {
        return findLeadingStocks(
                stocksByGroup,
                range,
                stock -> stock.changeRate().signum() < 0,
                Comparator.comparing(RatedStock::changeRate));
    }

    /** 시가총액이 큰 종목 가운데 조건에 맞는 종목을 순서대로 고른다. */
    private static List<HomeStock> findLeadingStocks(
            Map<String, List<RatedStock>> stocksByGroup,
            ValueRange range,
            Predicate<RatedStock> condition,
            Comparator<RatedStock> order) {
        return stocksByGroup.values().stream()
                .flatMap(List::stream)
                .filter(range::contains)
                .sorted(Comparator.comparing(RatedStock::marketValue).reversed())
                .limit(LARGE_STOCK_COUNT)
                .filter(condition)
                .sorted(order)
                .limit(LEADING_STOCK_COUNT)
                .map(stock -> new HomeStock(stock.code(), stock.name(), stock.changeRate()))
                .toList();
    }

    /** 하루 등락률을 이어 붙인 누적이 가장 큰 대분류. 모든 날에 값이 있는 대분류만 견주고, 오른 대분류가 없으면 null이다. */
    static MonthLeader findMonthLeader(YearMonth month, List<Map<String, BigDecimal>> days) {
        if (days.isEmpty()) {
            return null;
        }
        Map<String, BigDecimal> growthByGroup = new LinkedHashMap<>();
        for (String name : days.getFirst().keySet()) {
            if (days.stream().allMatch(day -> day.containsKey(name))) {
                growthByGroup.put(
                        name,
                        days.stream()
                                .map(day -> BigDecimal.ONE.add(day.get(name).divide(PERCENT)))
                                .reduce(BigDecimal.ONE, (a, b) -> a.multiply(b, MathContext.DECIMAL64)));
            }
        }
        return growthByGroup.entrySet().stream()
                .map(entry -> new MonthLeader(
                        month.toString(),
                        entry.getKey(),
                        entry.getValue()
                                .subtract(BigDecimal.ONE)
                                .multiply(PERCENT)
                                .setScale(RATE_SCALE, RoundingMode.HALF_UP)))
                .filter(leader -> leader.changeRate().compareTo(MIN_SHOWN_RATE) >= 0)
                .max(Comparator.comparing(MonthLeader::changeRate))
                .orElse(null);
    }

    /** 시가총액이 큰 순서로 skip개를 빼고 count위까지 담는 범위. 종목이 count개보다 적으면 아래로 제한이 없다. */
    static ValueRange createRankRange(Collection<List<RatedStock>> stocksOfGroups, int count, Integer skip) {
        List<BigDecimal> values = stocksOfGroups.stream()
                .flatMap(List::stream)
                .map(RatedStock::marketValue)
                .sorted(Comparator.reverseOrder())
                .toList();
        return new ValueRange(valueAtRank(values, count), skip == null ? null : valueAtRank(values, skip));
    }

    private static BigDecimal valueAtRank(List<BigDecimal> values, int rank) {
        return values.size() <= rank ? BigDecimal.ZERO : values.get(rank - 1);
    }
}
