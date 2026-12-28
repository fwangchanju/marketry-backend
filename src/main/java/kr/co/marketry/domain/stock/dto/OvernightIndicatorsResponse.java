package kr.co.marketry.domain.stock.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import kr.co.marketry.domain.stock.enums.OvernightIndicator;

/** 한 밤(한국 20시~다음 날 08시)의 시장 지표. 아직 한 번도 받지 못했으면 시각이 모두 null이고 목록이 비어 있다. */
public record OvernightIndicatorsResponse(
        Instant start, Instant end, Instant regularOpen, Instant regularClose, List<Indicator> indicators) {

    public static OvernightIndicatorsResponse empty() {
        return new OvernightIndicatorsResponse(null, null, null, null, List.of());
    }

    /**
     * price는 미국 정규장 마감 값(마감 전이면 지금 값), previousClose는 전일 종가, basePrice는 20시 값, endPrice는 08시까지의 마지막 값이다. 그
     * 밤에 거래가 없으면 price만 있고, 출처가 20시 값을 주지 않으면(금리는 늘) basePrice가 null이다.
     */
    public record Indicator(
            OvernightIndicator code,
            BigDecimal price,
            BigDecimal previousClose,
            BigDecimal basePrice,
            BigDecimal endPrice,
            List<Point> points) {}

    /** 5분 칸이 끝난 시각과 가격. */
    public record Point(Instant time, BigDecimal price) {}
}
