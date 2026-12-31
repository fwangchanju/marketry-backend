package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.stock.client.QuoteSource.PricePoint;
import kr.co.marketry.domain.stock.client.QuoteSource.RecentPrices;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse;
import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse.Indicator;
import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse.Point;
import kr.co.marketry.domain.stock.enums.OvernightIndicator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * HOME의 간밤 지표. 한국 20시부터 다음 날 08시까지 미국 선물, 미국 상장 종목, 환율, 금리, 원자재가 얼마나 움직였는지 낸다.
 *
 * <p>환율처럼 저장하지 않고 메모리에만 둔다. 출처가 최근 5거래일을 한 번에 줘서 서버를 다시 켜도 마지막 밤을 그대로 만들 수 있다. 받지 못하면
 * 마지막으로 만든 값을 그대로 둔다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OvernightIndicatorService {
    private static final LocalTime NIGHT_START = LocalTime.of(20, 0);
    private static final Duration NIGHT_LENGTH = Duration.ofHours(12);
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalTime REGULAR_OPEN = LocalTime.of(9, 30);
    private static final LocalTime REGULAR_CLOSE = LocalTime.of(16, 0);
    private static final Duration SLOT = Duration.ofMinutes(5);
    // 하루 종일 거래되는 지표의 20시 값으로 인정하는 가장 오래된 값. 미국 조기 폐장일에는 출처가 선물의 14시~23시 반 값을 빼고 준다(2026-12-24).
    private static final Duration BASE_MAX_AGE = Duration.ofHours(1);
    // 최근 5거래일 자료가 덮는 기간. 연휴가 끼어도 마지막 밤을 찾을 만큼 거슬러 본다.
    private static final int LOOKBACK_DAYS = 10;
    private static final int SPIKE_FILTER_PASSES = 2;

    private final QuoteSources sources;
    private volatile OvernightIndicatorsResponse latest = OvernightIndicatorsResponse.empty();
    // 마지막으로 받을 때 오지 않은 지표. 이전 값을 그대로 보이고 있어도 여기에는 남는다.
    private volatile List<OvernightIndicator> missing = List.of(OvernightIndicator.values());

    public OvernightIndicatorsResponse findLatest() {
        return latest;
    }

    public List<OvernightIndicator> findMissing() {
        return missing;
    }

    /** 지표를 다시 받아 가장 최근 밤을 만든다. */
    public void refresh() {
        refresh(Instant.now());
    }

    synchronized void refresh(Instant now) {
        missing = List.of(OvernightIndicator.values());
        try {
            List<RecentPrices> prices = sources.of(Country.US)
                    .fetchRecentPrices(Stream.of(OvernightIndicator.values())
                            .map(OvernightIndicator::getInstrument)
                            .toList());
            OvernightIndicatorsResponse created = createLatestNight(prices, now);
            if (created.indicators().isEmpty()) {
                log.warn("[간밤지표] 최근 밤의 값이 없음, 이전 값 유지 | context : {}", prices.size());
                return;
            }
            latest = keepMissing(latest, created);
            missing = Stream.of(OvernightIndicator.values())
                    .filter(code -> created.indicators().stream().noneMatch(indicator -> indicator.code() == code))
                    .toList();
        } catch (Exception e) {
            log.warn("[간밤지표] 받기 실패, 이전 값 유지", e);
        }
    }

    // 같은 밤에 이번 응답에서만 빠진 지표는 조금 전 값을 그대로 보인다.
    private static OvernightIndicatorsResponse keepMissing(
            OvernightIndicatorsResponse before, OvernightIndicatorsResponse created) {
        if (created.start().equals(before.start()) == false) {
            return created;
        }
        Map<OvernightIndicator, Indicator> byCode = new HashMap<>();
        before.indicators().forEach(indicator -> byCode.put(indicator.code(), indicator));
        created.indicators().forEach(indicator -> byCode.put(indicator.code(), indicator));
        return new OvernightIndicatorsResponse(
                created.start(),
                created.end(),
                created.regularOpen(),
                created.regularClose(),
                Stream.of(OvernightIndicator.values())
                        .filter(byCode::containsKey)
                        .map(byCode::get)
                        .toList());
    }

    /**
     * S&P 500 선물이 20시 이후 거래된 가장 최근 밤을 쓴다. 주말과 미국 휴장일에는 그 앞의 밤이 남는다. 선물이 비어 오면 받은 지표 가운데 앞 순서의 것으로
     * 밤을 찾아, 받은 지표는 그대로 보인다.
     */
    static OvernightIndicatorsResponse createLatestNight(List<RecentPrices> prices, Instant now) {
        Map<String, RecentPrices> byCode = new HashMap<>();
        // 가격이 통째로 비어 온 지표는 그 밤에 거래가 없던 것이 아니라 받지 못한 것이다.
        prices.stream()
                .filter(recent -> recent.prices().isEmpty() == false)
                .forEach(recent -> byCode.put(recent.symbol(), recent));
        RecentPrices lead = Stream.of(OvernightIndicator.values())
                .map(code -> byCode.get(code.getInstrument().code()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        if (lead == null) {
            return OvernightIndicatorsResponse.empty();
        }
        LocalDate today = now.atZone(Zone.KST.zoneId()).toLocalDate();
        for (int daysAgo = 0; daysAgo <= LOOKBACK_DAYS; daysAgo++) {
            Night night = Night.of(today.minusDays(daysAgo));
            if (pointsBetween(lead, night.start(), night.end()).isEmpty()) {
                continue;
            }
            List<Indicator> indicators = new ArrayList<>();
            for (OvernightIndicator code : OvernightIndicator.values()) {
                RecentPrices recent = byCode.get(code.getInstrument().code());
                Indicator indicator = recent == null ? null : toIndicator(code, recent, night, now);
                if (indicator != null) {
                    indicators.add(indicator);
                }
            }
            return new OvernightIndicatorsResponse(
                    night.start(), night.end(), night.regularOpen(), night.regularClose(), indicators);
        }
        return OvernightIndicatorsResponse.empty();
    }

    private static Indicator toIndicator(OvernightIndicator code, RecentPrices recent, Night night, Instant now) {
        Map.Entry<LocalDate, BigDecimal> previous = recent.dailyCloses().lowerEntry(night.date());
        if (previous == null) {
            return null;
        }
        List<Point> points = pointsBetween(recent, night.start(), code.isAllDay() ? night.end() : night.regularClose());
        if (points.isEmpty()) {
            return new Indicator(code, previous.getValue(), null, null, null, List.of());
        }
        BigDecimal end = points.getLast().price();
        BigDecimal price = end;
        if (code.isAllDay()) {
            List<Point> untilClose = pointsBetween(recent, night.start(), night.regularClose());
            price = untilClose.isEmpty() ? end : untilClose.getLast().price();
        } else if (now.isBefore(night.regularClose()) == false) {
            // 5분 가격의 마지막 값에는 마감 동시호가가 없어 일봉 종가를 쓴다.
            price = recent.dailyCloses().getOrDefault(night.date(), end);
            end = price;
        }
        return new Indicator(
                code, price, previous.getValue(), findBasePrice(code, recent, night), end, toChartPoints(points, end));
    }

    /** 20시 직전의 마지막 값. 출처가 금리의 20시 값을 주지 않으므로 금리는 비운다. 앞 마감 값을 쓰면 전일 대비와 같은 수치가 된다(2026-12-28 사용자 결정). */
    private static BigDecimal findBasePrice(OvernightIndicator code, RecentPrices recent, Night night) {
        if (code == OvernightIndicator.US_TREASURY_10Y) {
            return null;
        }
        List<Point> before = pointsBetween(recent, Instant.EPOCH, night.start());
        if (before.isEmpty()) {
            return null;
        }
        Point last = before.getLast();
        if (code.isAllDay() && last.time().isBefore(night.start().minus(BASE_MAX_AGE))) {
            return null;
        }
        return last.price();
    }

    // 시각이 from 뒤부터 until까지인 값.
    private static List<Point> pointsBetween(RecentPrices recent, Instant from, Instant until) {
        return toPoints(recent.prices()).stream()
                .filter(point -> point.time().isAfter(from) && point.time().isAfter(until) == false)
                .toList();
    }

    /**
     * 5분 칸은 칸이 끝난 시각의 값으로 본다. 장중에 출처는 맨 끝에 지금 값을 체결 시각(5분에 맞지 않는 시각)으로 하나 더 주므로 그 시각을 그대로 쓰고, 아직
     * 끝나지 않은 칸은 지금 값과 겹쳐서 뺀다.
     */
    private static List<Point> toPoints(List<PricePoint> prices) {
        if (prices.isEmpty()) {
            return List.of();
        }
        PricePoint last = prices.getLast();
        if (last.time().getEpochSecond() % SLOT.toSeconds() == 0) {
            return prices.stream()
                    .map(price -> new Point(price.time().plus(SLOT), price.price()))
                    .toList();
        }
        List<Point> points = new ArrayList<>();
        for (PricePoint price : prices.subList(0, prices.size() - 1)) {
            Instant slotEnd = price.time().plus(SLOT);
            if (slotEnd.isAfter(last.time())) {
                continue;
            }
            points.add(new Point(slotEnd, price.price()));
        }
        points.add(new Point(last.time(), last.price()));
        return points;
    }

    /** 거래가 얇은 시간에 한 칸만 튀는 값을 앞뒤 값으로 누른다. 첫 값은 그대로 두고 마지막 값은 화면 수치와 같게 맞춘다. */
    static List<Point> toChartPoints(List<Point> points, BigDecimal end) {
        List<Point> smoothed = points;
        for (int pass = 0; pass < SPIKE_FILTER_PASSES; pass++) {
            List<Point> next = new ArrayList<>(smoothed);
            for (int index = 1; index < smoothed.size() - 1; index++) {
                BigDecimal median = Stream.of(smoothed.get(index - 1), smoothed.get(index), smoothed.get(index + 1))
                        .map(Point::price)
                        .sorted()
                        .toList()
                        .get(1);
                next.set(index, new Point(smoothed.get(index).time(), median));
            }
            smoothed = next;
        }
        smoothed = new ArrayList<>(smoothed);
        smoothed.set(smoothed.size() - 1, new Point(smoothed.getLast().time(), end));
        return smoothed;
    }

    /** date는 밤이 시작한 한국 날짜이고, 그 밤에 열리는 미국 장의 날짜와 같다. */
    private record Night(LocalDate date, Instant start, Instant end, Instant regularOpen, Instant regularClose) {
        static Night of(LocalDate date) {
            Instant start = date.atTime(NIGHT_START).atZone(Zone.KST.zoneId()).toInstant();
            return new Night(
                    date,
                    start,
                    start.plus(NIGHT_LENGTH),
                    date.atTime(REGULAR_OPEN).atZone(NEW_YORK).toInstant(),
                    date.atTime(REGULAR_CLOSE).atZone(NEW_YORK).toInstant());
        }
    }
}
