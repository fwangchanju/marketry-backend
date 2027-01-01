package kr.co.marketry.domain.stock.collector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 일본 거래일 판정과 지도 구성 종목의 기준 목록이다. */
public final class JapanMarketReference {
    private static final String TOP_RESOURCE = "japan-top-500.csv";

    private JapanMarketReference() {}

    public static boolean isKnownHoliday(LocalDate date) {
        return MarketHolidays.isClosed("일본", date);
    }

    public static LocalDate previousTradingDay(LocalDate date) {
        LocalDate candidate = date.minus(1, ChronoUnit.DAYS);
        while (isKnownHoliday(candidate)) candidate = candidate.minusDays(1);
        return candidate;
    }

    /** 화면에 보이는 시가총액 상위 500개의 종목코드와 처음 이름. 프론트의 japanStocks.json과 같은 값이라 목록을 바꿀 때 함께 바꾼다. */
    public static Map<String, String> screenNames() {
        return ResourceLines.read(TOP_RESOURCE).stream()
                .map(line -> line.split(",", 2))
                .collect(Collectors.toUnmodifiableMap(fields -> fields[0], fields -> fields[1]));
    }

    public static Set<String> constituentCodes() {
        try (var input = JapanMarketReference.class.getResourceAsStream("/japan-constituents.txt")) {
            if (input == null) throw new IllegalStateException("일본 지도 종목 기준 파일이 없습니다");
            Set<String> codes = new String(input.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .filter(line -> !line.isBlank())
                    .collect(Collectors.toUnmodifiableSet());
            // 시가총액 상위 500개(화면)와 500위 밖의 닛케이 225 종목을 함께 받는다(2026-12-25 사용자 결정).
            if (codes.size() < 500) throw new IllegalStateException("일본 지도 종목 기준이 500개보다 적습니다");
            return codes;
        } catch (IOException error) {
            throw new IllegalStateException("일본 지도 종목 기준을 읽지 못했습니다", error);
        }
    }
}
