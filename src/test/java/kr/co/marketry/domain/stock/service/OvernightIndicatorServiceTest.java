package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.PricePoint;
import kr.co.marketry.domain.stock.client.QuoteSource.RecentPrices;
import kr.co.marketry.domain.stock.client.QuoteSourceFixtures;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse;
import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse.Indicator;
import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse.Point;
import kr.co.marketry.domain.stock.enums.OvernightIndicator;
import org.junit.jupiter.api.Test;

/** 2026-12-23(수) 밤을 기준으로 본다. 겨울이라 미국 정규장은 한국 23:30~06:00이다. */
class OvernightIndicatorServiceTest {
    private static final Instant MORNING_AFTER = kst("2026-12-24T09:00");

    @Test
    void 밤은_한국_20시부터_08시까지이고_미국_정규장_시각을_함께_준다() {
        OvernightIndicatorsResponse night = create(MORNING_AFTER, futures());

        assertThat(night.start()).isEqualTo(kst("2026-12-23T20:00"));
        assertThat(night.end()).isEqualTo(kst("2026-12-24T08:00"));
        assertThat(night.regularOpen()).isEqualTo(kst("2026-12-23T23:30"));
        assertThat(night.regularClose()).isEqualTo(kst("2026-12-24T06:00"));
    }

    @Test
    void 서머타임에는_정규장이_한_시간_이르다() {
        RecentPrices summer = recent(
                "SP500_FUTURES",
                Map.of("2026-07-14", "100"),
                bar("2026-07-15T19:55", "101"),
                bar("2026-07-15T21:00", "102"));

        OvernightIndicatorsResponse night = create(kst("2026-07-16T09:00"), summer);

        assertThat(night.regularOpen()).isEqualTo(kst("2026-07-15T22:30"));
        assertThat(night.regularClose()).isEqualTo(kst("2026-07-16T05:00"));
    }

    @Test
    void 선물은_정규장_마감_값과_08시_값을_따로_준다() {
        Indicator futures = find(create(MORNING_AFTER, futures()), OvernightIndicator.SP500_FUTURES);

        assertThat(futures.previousClose()).isEqualByComparingTo("7383.5");
        assertThat(futures.basePrice()).isEqualByComparingTo("7394.25");
        assertThat(futures.price()).isEqualByComparingTo("7442.25");
        assertThat(futures.endPrice()).isEqualByComparingTo("7453.25");
    }

    @Test
    void 미국_종목은_마감_뒤_일봉_종가를_쓰고_시간외_거래는_넣지_않는다() {
        RecentPrices soxx = recent(
                "SOXX",
                Map.of("2026-12-22", "140.61", "2026-12-23", "143.13"),
                bar("2026-12-23T19:55", "140.04"),
                bar("2026-12-23T23:30", "141.00"),
                bar("2026-12-24T05:55", "143.00"),
                bar("2026-12-24T07:55", "150.00"));

        Indicator indicator = find(create(MORNING_AFTER, futures(), soxx), OvernightIndicator.SOXX);

        assertThat(indicator.price()).isEqualByComparingTo("143.13");
        assertThat(indicator.endPrice()).isEqualByComparingTo("143.13");
        assertThat(indicator.points().getLast())
                .isEqualTo(new Point(kst("2026-12-24T06:00"), new BigDecimal("143.13")));
    }

    @Test
    void 미국_종목은_장이_끝나기_전에는_지금_값을_쓴다() {
        RecentPrices soxx = recent(
                "SOXX",
                Map.of("2026-12-22", "140.61", "2026-12-23", "999"),
                bar("2026-12-23T19:55", "140.04"),
                bar("2026-12-23T23:30", "141.00"));

        Indicator indicator = find(create(kst("2026-12-23T23:40"), futures(), soxx), OvernightIndicator.SOXX);

        assertThat(indicator.price()).isEqualByComparingTo("141.00");
    }

    @Test
    void 장중의_맨_끝_값은_체결_시각_그대로이고_끝나지_않은_칸은_뺀다() {
        RecentPrices futures = recent(
                "SP500_FUTURES",
                Map.of("2026-12-22", "7383.5"),
                bar("2026-12-23T19:55", "7394.25"),
                bar("2026-12-23T22:45", "7400"),
                bar("2026-12-23T22:50", "7401"),
                bar("2026-12-23T22:53:57", "7402"));

        Indicator indicator = find(create(kst("2026-12-23T22:54"), futures), OvernightIndicator.SP500_FUTURES);

        assertThat(indicator.points())
                .extracting(Point::time)
                .containsExactly(kst("2026-12-23T22:50"), kst("2026-12-23T22:53:57"));
        assertThat(indicator.price()).isEqualByComparingTo("7402");
        assertThat(indicator.basePrice()).isEqualByComparingTo("7394.25");
    }

    @Test
    void 출처가_선물의_20시_값을_빼고_주면_기준값을_비운다() {
        RecentPrices gap = recent(
                "SP500_FUTURES",
                Map.of("2026-12-23", "7441.5"),
                bar("2026-12-24T13:55", "7454.75"),
                bar("2026-12-24T23:30", "7460"));

        Indicator futures = find(create(kst("2026-12-25T09:00"), gap), OvernightIndicator.SP500_FUTURES);

        assertThat(futures.basePrice()).isNull();
        assertThat(futures.price()).isEqualByComparingTo("7460");
    }

    @Test
    void 금리는_출처에_20시_값이_없어_기준값을_비운다() {
        RecentPrices treasury = recent(
                "US_TREASURY_10Y",
                Map.of("2026-12-22", "5.011", "2026-12-23", "5.028"),
                bar("2026-12-23T04:55", "5.011"),
                bar("2026-12-23T22:20", "5.020"),
                bar("2026-12-24T04:55", "5.028"));

        Indicator indicator = find(create(MORNING_AFTER, futures(), treasury), OvernightIndicator.US_TREASURY_10Y);

        assertThat(indicator.basePrice()).isNull();
        assertThat(indicator.previousClose()).isEqualByComparingTo("5.011");
    }

    @Test
    void 그_밤에_거래가_없는_지표는_전_종가만_준다() {
        RecentPrices soxx = recent("SOXX", Map.of("2026-12-22", "140.61"), bar("2026-12-23T05:55", "140.61"));

        Indicator indicator = find(create(MORNING_AFTER, futures(), soxx), OvernightIndicator.SOXX);

        assertThat(indicator.price()).isEqualByComparingTo("140.61");
        assertThat(indicator.previousClose()).isNull();
        assertThat(indicator.points()).isEmpty();
    }

    @Test
    void 주말과_낮에는_마지막_밤을_그대로_준다() {
        assertThat(create(kst("2026-12-26T14:00"), futures()).start()).isEqualTo(kst("2026-12-23T20:00"));
        assertThat(create(kst("2026-12-24T19:59"), futures()).start()).isEqualTo(kst("2026-12-23T20:00"));
    }

    @Test
    void 모든_지표는_5분_값을_준다() {
        RecentPrices nvidia = recent(
                "NVDA", Map.of("2026-12-22", "134.93"), bar("2026-12-23T19:55", "136"), bar("2026-12-23T23:30", "137"));

        Indicator indicator = find(create(MORNING_AFTER, futures(), nvidia), OvernightIndicator.NVIDIA);

        assertThat(indicator.price()).isEqualByComparingTo("137");
        assertThat(indicator.points()).hasSize(1);
    }

    @Test
    void 한_칸만_튀는_값은_누르고_마지막_값은_화면_수치와_맞춘다() {
        List<Point> points = new ArrayList<>();
        for (String price : List.of("100", "101", "150", "102", "103")) {
            points.add(new Point(MORNING_AFTER.plusSeconds(300L * points.size()), new BigDecimal(price)));
        }

        List<Point> chart = OvernightIndicatorService.toChartPoints(points, new BigDecimal("104"));

        assertThat(chart)
                .extracting(point -> point.price().toPlainString())
                .containsExactly("100", "101", "102", "103", "104");
    }

    @Test
    void 받기에_실패하면_마지막으로_만든_밤을_그대로_둔다() {
        QuoteSource source = QuoteSourceFixtures.mockSource();
        OvernightIndicatorService service = new OvernightIndicatorService(QuoteSources.of(source));
        when(source.fetchRecentPrices(anyList())).thenReturn(List.of(futures()));
        service.refresh(MORNING_AFTER);
        when(source.fetchRecentPrices(anyList())).thenThrow(new RuntimeException("야후 막힘"));

        service.refresh(MORNING_AFTER);

        assertThat(service.findLatest().indicators()).hasSize(1);
    }

    @Test
    void 같은_밤에_이번_응답에서만_빠진_지표는_이전_값을_보인다() {
        QuoteSource source = QuoteSourceFixtures.mockSource();
        OvernightIndicatorService service = new OvernightIndicatorService(QuoteSources.of(source));
        RecentPrices nvidia = recent("NVDA", Map.of("2026-12-22", "134.93"), bar("2026-12-23T23:30", "137"));
        when(source.fetchRecentPrices(anyList())).thenReturn(List.of(futures(), nvidia), List.of(futures()));

        service.refresh(MORNING_AFTER);
        service.refresh(MORNING_AFTER);

        assertThat(service.findLatest().indicators())
                .extracting(Indicator::code)
                .containsExactly(OvernightIndicator.SP500_FUTURES, OvernightIndicator.NVIDIA);
    }

    @Test
    void 선물이_비어_와도_받은_지표는_보이고_못_받은_지표로_남긴다() {
        QuoteSource source = QuoteSourceFixtures.mockSource();
        OvernightIndicatorService service = new OvernightIndicatorService(QuoteSources.of(source));
        RecentPrices emptyFutures = recent("SP500_FUTURES", Map.of("2026-12-22", "7383.5"));
        RecentPrices nvidia = recent("NVDA", Map.of("2026-12-22", "134.93"), bar("2026-12-23T23:30", "137"));
        when(source.fetchRecentPrices(anyList())).thenReturn(List.of(emptyFutures, nvidia));

        service.refresh(MORNING_AFTER);

        assertThat(service.findLatest().start()).isEqualTo(kst("2026-12-23T20:00"));
        assertThat(service.findLatest().indicators())
                .extracting(Indicator::code)
                .containsExactly(OvernightIndicator.NVIDIA);
        assertThat(service.findMissing())
                .contains(OvernightIndicator.SP500_FUTURES)
                .doesNotContain(OvernightIndicator.NVIDIA);
    }

    private static RecentPrices futures() {
        return recent(
                "SP500_FUTURES",
                Map.of("2026-12-22", "7383.5", "2026-12-23", "7441.5"),
                bar("2026-12-23T19:55", "7394.25"),
                bar("2026-12-23T23:30", "7408.5"),
                bar("2026-12-24T05:55", "7442.25"),
                bar("2026-12-24T06:55", "7453.25"));
    }

    private static OvernightIndicatorsResponse create(Instant now, RecentPrices... prices) {
        return OvernightIndicatorService.createLatestNight(List.of(prices), now);
    }

    private static Indicator find(OvernightIndicatorsResponse night, OvernightIndicator code) {
        return night.indicators().stream()
                .filter(indicator -> indicator.code() == code)
                .findFirst()
                .orElseThrow();
    }

    private static RecentPrices recent(String code, Map<String, String> closes, PricePoint... prices) {
        TreeMap<LocalDate, BigDecimal> daily = new TreeMap<>();
        closes.forEach((date, close) -> daily.put(LocalDate.parse(date), new BigDecimal(close)));
        return new RecentPrices(code, List.of(prices), daily);
    }

    /** 한국 시각에 시작하는 5분 칸. */
    private static PricePoint bar(String time, String price) {
        return new PricePoint(kst(time), new BigDecimal(price));
    }

    private static Instant kst(String time) {
        return LocalDateTime.parse(time).atZone(Zone.KST.zoneId()).toInstant();
    }
}
