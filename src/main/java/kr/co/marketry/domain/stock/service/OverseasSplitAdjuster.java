package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.client.QuoteSource.Split;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 일본·미국 종목이 분할·병합되면 이미 저장한 그 앞의 가격을 지금 기준으로 고친다(2026-12-16). 야후는 분할 뒤 과거 일봉 전체를 새 기준으로
 * 바꿔 주지만 우리는 하루치씩 쌓아 두므로, 그대로 두면 분할일에 가격이 끊긴다(2026-11-20 SNDK 8대 1).
 *
 * <p>분할 여부는 최근 일봉의 저장 종가와 야후 종가를 비교해 정한다. 앞쪽 날짜들만 같은 비율로 어긋나면 분할이다. 고친 뒤에는 두 값이 같아지므로
 * 여러 번 불러도 두 번 고치지 않는다.
 *
 * <p>야후가 분할일 바로 앞 하루만 새 기준으로 바꾸고 그 앞은 옛 가격으로 둘 때가 있다(2026-12-29 호리바 등 일본 5종목). 이때는 위 비교로 알 수
 * 없고, 우리 값만 고친 뒤 다시 비교하면 거꾸로 되돌린다. 그래서 야후가 분할 정보를 함께 주면 비교하지 않고 그 날짜와 비율로 고친다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OverseasSplitAdjuster {
    /** 확인할 일봉 범위. */
    public static final int LOOKBACK_DAYS = 14;

    private static final int MIN_EVIDENCE_DAYS = 2;
    private static final BigDecimal SAME_PRICE_TOLERANCE = new BigDecimal("0.01");
    private static final BigDecimal SAME_RATIO_TOLERANCE = new BigDecimal("0.005");
    private static final BigDecimal JUMP_MIN = new BigDecimal("0.7");
    private static final BigDecimal JUMP_MAX = new BigDecimal("1.4");

    private final OverseasStockQuoteRepository quotes;
    private final OverseasStockDailyRepository dailies;

    /** 전일 종가와 지금 가격이 분할을 의심할 만큼 벌어졌는지. 실제 급등락일 수도 있어 일봉 비교로 다시 확인한다. */
    public static boolean isJump(BigDecimal previousClose, BigDecimal price) {
        if (previousClose == null || price == null || previousClose.signum() <= 0) {
            return false;
        }
        BigDecimal ratio = price.divide(previousClose, MathContext.DECIMAL64);
        return ratio.compareTo(JUMP_MIN) < 0 || ratio.compareTo(JUMP_MAX) > 0;
    }

    /**
     * 분할이면 분할일 앞의 시세와 일봉을 모두 고치고 true를 돌려준다. 시가총액은 분할로 바뀌지 않으므로 그대로 둔다.
     *
     * @param date 이 날짜 앞의 저장값만 고친다
     */
    @Transactional
    public boolean adjustPast(String market, String stockCode, LocalDate date, List<DailyBar> bars) {
        Map<LocalDate, BigDecimal> sourceCloses = new HashMap<>();
        bars.forEach(bar -> sourceCloses.put(bar.date(), bar.close()));
        Split split = bars.stream()
                .map(DailyBar::split)
                .filter(found -> found != null && found.date().isAfter(date) == false)
                .max(Comparator.comparing(Split::date))
                .orElse(null);
        if (split != null) {
            return adjustBySplit(market, stockCode, split, bars, sourceCloses);
        }
        List<OverseasStockDaily> recent =
                dailies.findByIdMarketAndIdStockCodeAndIdTradeDateGreaterThanEqualOrderByIdTradeDateAsc(
                        market, stockCode, date.minusDays(LOOKBACK_DAYS));
        List<BigDecimal> ratios = new ArrayList<>();
        LocalDate splitDate = date;
        BigDecimal lastChangedClose = null;
        for (OverseasStockDaily daily : recent) {
            LocalDate day = daily.getId().getTradeDate();
            BigDecimal sourceClose = sourceCloses.get(day);
            if (day.isBefore(date) == false
                    || sourceClose == null
                    || daily.getClosePrice().signum() <= 0) {
                continue;
            }
            BigDecimal ratio = sourceClose.divide(daily.getClosePrice(), MathContext.DECIMAL64);
            boolean same = ratio.subtract(BigDecimal.ONE).abs().compareTo(SAME_PRICE_TOLERANCE) <= 0;
            if (same && splitDate.equals(date)) {
                splitDate = day;
            } else if (same == false && splitDate.equals(date) == false) {
                // 맞는 날 뒤에 다시 어긋나면 분할이 아니라 하루치 값이 다른 것이다.
                return false;
            }
            if (same == false) {
                ratios.add(ratio);
                lastChangedClose = sourceClose;
            }
        }
        if (ratios.size() < MIN_EVIDENCE_DAYS) {
            return false;
        }
        // 야후 일봉 자체가 분할일에서 끊겨 있으면 야후가 앞 날짜를 아직 안 바꾼 것이다. 이미 고친 우리 값을 되돌리지 않는다.
        if (isJump(lastChangedClose, sourceCloses.get(splitDate))) {
            return false;
        }
        BigDecimal factor = ratios.getLast();
        for (BigDecimal ratio : ratios) {
            if (ratio.divide(factor, MathContext.DECIMAL64)
                            .subtract(BigDecimal.ONE)
                            .abs()
                            .compareTo(SAME_RATIO_TOLERANCE)
                    > 0) {
                return false;
            }
        }
        LocalDate firstUnchanged = splitDate;
        quotes.findAllByIdMarketAndIdStockCode(market, stockCode).stream()
                .filter(quote -> quote.getId().getSnapshotTime().toLocalDate().isBefore(firstUnchanged))
                .forEach(quote -> quote.adjustPrice(factor, false));
        dailies.findAllByIdMarketAndIdStockCode(market, stockCode).stream()
                .filter(daily -> daily.getId().getTradeDate().isBefore(firstUnchanged))
                .forEach(daily -> daily.adjustPrice(factor));
        log.info("[해외 분할 보정] {} {} {} 앞의 가격을 고쳤습니다 | context : {}", market, stockCode, firstUnchanged, factor);
        return true;
    }

    /** 야후가 알려 준 분할로 고친다. 분할일 앞의 가격과, 옛 전일 종가로 이미 저장한 분할일 이후의 등락률·시가총액을 바로잡는다. */
    private boolean adjustBySplit(
            String market,
            String stockCode,
            Split split,
            List<DailyBar> bars,
            Map<LocalDate, BigDecimal> sourceCloses) {
        BigDecimal factor = split.priceFactor();
        if (isClose(factor, BigDecimal.ONE)) {
            return false;
        }
        List<OverseasStockDaily> pastDailies = dailies.findAllByIdMarketAndIdStockCode(market, stockCode).stream()
                .filter(daily -> daily.getId().getTradeDate().isBefore(split.date()))
                .toList();
        OverseasStockDaily previous = pastDailies.stream()
                .max(Comparator.comparing(daily -> daily.getId().getTradeDate()))
                .orElse(null);
        if (previous == null || previous.getClosePrice().signum() <= 0) {
            return false;
        }
        List<OverseasStockQuote> stored = quotes.findAllByIdMarketAndIdStockCode(market, stockCode);
        boolean adjusted = false;
        if (isBeforeSplitPrice(
                previous.getClosePrice(),
                sourceCloses.get(previous.getId().getTradeDate()),
                firstCloseFrom(split.date(), bars),
                factor)) {
            stored.stream()
                    .filter(quote -> dateOf(quote).isBefore(split.date()))
                    .forEach(quote -> quote.adjustPrice(factor, false));
            pastDailies.forEach(daily -> daily.adjustPrice(factor));
            adjusted = true;
        }
        adjusted |= repairFromSplitDate(stored, split, previous.getClosePrice());
        if (adjusted) {
            log.info("[해외 분할 보정] {} {} {} 분할로 저장값을 고쳤습니다 | context : {}", market, stockCode, split.date(), factor);
        }
        return adjusted;
    }

    /**
     * 저장된 분할 전날 종가가 아직 옛 기준인지. 야후의 그날 종가가 분할 비율만큼 다르면 옛 기준이다. 야후도 아직 바꾸지 않았으면 분할일 가격이
     * 저장값에서 바로 이어지는지, 비율을 곱한 값에서 이어지는지로 정한다. 비율이 작으면 실제 등락과 구분할 수 없어 야후가 바꿀 때까지 둔다.
     */
    private static boolean isBeforeSplitPrice(
            BigDecimal storedClose, BigDecimal sourceClose, BigDecimal splitDayClose, BigDecimal factor) {
        if (sourceClose != null && isClose(sourceClose.divide(storedClose, MathContext.DECIMAL64), factor)) {
            return true;
        }
        if (splitDayClose == null || isJump(BigDecimal.ONE, factor) == false) {
            return false;
        }
        double move = Math.log(splitDayClose.doubleValue() / storedClose.doubleValue());
        return Math.abs(move - Math.log(factor.doubleValue())) < Math.abs(move);
    }

    /** previousClose는 이미 새 기준인 분할 전날 종가다. 맞게 저장된 줄은 바꾸지 않는다. */
    private static boolean repairFromSplitDate(List<OverseasStockQuote> stored, Split split, BigDecimal previousClose) {
        BigDecimal factor = split.priceFactor();
        OverseasStockQuote before = stored.stream()
                .filter(quote -> dateOf(quote).isBefore(split.date()))
                .max(Comparator.comparing(quote -> quote.getId().getSnapshotTime()))
                .orElse(null);
        boolean repaired = false;
        for (OverseasStockQuote quote : stored) {
            if (dateOf(quote).isBefore(split.date())) {
                continue;
            }
            if (dateOf(quote).equals(split.date())
                    && isClose(quote.getLastPrice().multiply(factor), previousClose)) {
                quote.changeLastPrice(previousClose);
                repaired = true;
            }
            // 시가총액은 앞 줄에 가격 비율을 곱해 이어 가므로, 한 번 옛 가격과 비교하면 그 뒤가 모두 분할 비율만큼 작아진다.
            if (before != null && isClose(sharesOf(quote), sharesOf(before).multiply(factor))) {
                quote.changeMarketValue(quote.getTotalMarketValue().divide(factor, 0, RoundingMode.HALF_UP));
                repaired = true;
            }
        }
        return repaired;
    }

    private static BigDecimal sharesOf(OverseasStockQuote quote) {
        return quote.getTotalMarketValue().divide(quote.getCurrentPrice(), MathContext.DECIMAL64);
    }

    private static LocalDate dateOf(OverseasStockQuote quote) {
        return quote.getId().getSnapshotTime().toLocalDate();
    }

    private static BigDecimal firstCloseFrom(LocalDate date, List<DailyBar> bars) {
        return bars.stream()
                .filter(bar -> bar.date().isBefore(date) == false)
                .min(Comparator.comparing(DailyBar::date))
                .map(DailyBar::close)
                .orElse(null);
    }

    private static boolean isClose(BigDecimal value, BigDecimal target) {
        return value.subtract(target).abs().compareTo(target.abs().multiply(SAME_PRICE_TOLERANCE)) <= 0;
    }
}
