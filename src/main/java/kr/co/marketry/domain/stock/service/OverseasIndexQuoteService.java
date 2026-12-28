package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.repository.OverseasIndexQuoteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 해외 지수의 장중 등락률. 그래프에서 오늘이나 최근 며칠의 지수 막대를 그릴 때 쓴다. */
@Service
@RequiredArgsConstructor
public class OverseasIndexQuoteService {
    private static final Set<String> INDEX_MARKETS = Set.of("NIKKEI225", "SP500", "TAIEX");
    private static final String TAIWAN_INDEX_MARKET = "TAIEX";
    private static final int SLOT_MINUTES = 5;

    private final OverseasIndexQuoteRepository repository;

    /** 그 날짜의 저장된 값을 시각 순서로. 값이 없는 날(휴장·보관 기간 밖)은 빈 목록이다. */
    @Transactional(readOnly = true)
    public List<IndexQuote> findQuotes(String indexMarket, LocalDate date) {
        if (INDEX_MARKETS.contains(indexMarket) == false) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT);
        }
        return repository
                .findByIdMarketAndIdSnapshotTimeGreaterThanEqualAndIdSnapshotTimeLessThanOrderByIdSnapshotTimeAsc(
                        indexMarket, date.atStartOfDay(), date.plusDays(1).atStartOfDay())
                .stream()
                .filter(quote -> isShown(indexMarket, quote.getId().getSnapshotTime()))
                .map(quote -> new IndexQuote(quote.getId().getSnapshotTime(), quote.getChangeRate()))
                .toList();
    }

    // 2026-12-28까지 대만 지수는 5분 칸 사이에 야후의 실시간 값도 저장했다. 이미 저장된 그 값을 뺀다.
    private static boolean isShown(String indexMarket, LocalDateTime time) {
        return TAIWAN_INDEX_MARKET.equals(indexMarket) == false
                || (time.getMinute() % SLOT_MINUTES == 0 && time.getSecond() == 0);
    }

    public record IndexQuote(LocalDateTime snapshotTime, BigDecimal changeRate) {}
}
