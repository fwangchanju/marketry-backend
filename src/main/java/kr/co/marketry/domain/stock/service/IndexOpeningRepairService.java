package kr.co.marketry.domain.stock.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.MarketOverviewSnapshot;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.MarketOverviewSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 개장 정각에 받아 전일 종가가 들어간 코스피·코스닥의 지난 개장 칸을 지수 일봉의 시가로 바꾼다. 앞으로의 칸은 수집기가 개장 1분 뒤에 다시
 * 받으므로 지난 날짜에만 쓴다. 등락이 있는 칸과 일봉이 없는 날은 건드리지 않고, 거래대금과 종목 수는 알 수 없어 그대로 둔다.
 */
@Service
@RequiredArgsConstructor
public class IndexOpeningRepairService {
    private final MarketOverviewSnapshotRepository snapshotRepository;
    private final MarketIndexDailyRepository indexRepository;
    private final MarketCalendarTimeService calendarTimeService;
    private final TransactionTemplate transactionTemplate;

    public List<OpeningChange> preview(LocalDate from, LocalDate to) {
        return change(from, to, false);
    }

    public List<OpeningChange> repair(LocalDate from, LocalDate to) {
        return change(from, to, true);
    }

    private List<OpeningChange> change(LocalDate from, LocalDate to, boolean apply) {
        Map<MarketIndexDaily.Id, MarketIndexDaily> dailyById =
                indexRepository.findByIdTradeDateBetweenOrderByIdTradeDateAsc(from, to).stream()
                        .collect(Collectors.toMap(MarketIndexDaily::getId, Function.identity()));
        // 달력 조회는 따로 트랜잭션을 열므로, 연결을 두 개 잡지 않게 바꾸는 트랜잭션보다 먼저 끝낸다.
        List<LocalDateTime> openings = dailyById.keySet().stream()
                .map(MarketIndexDaily.Id::getTradeDate)
                .distinct()
                .map(calendarTimeService::findRegularMarketStart)
                .flatMap(Optional::stream)
                .toList();
        return transactionTemplate.execute(status -> {
            List<OpeningChange> changes = new ArrayList<>();
            for (MarketOverviewSnapshot snapshot :
                    snapshotRepository.findBySnapshotTimeInOrderBySnapshotTimeAscMarketTypeAsc(openings)) {
                MarketIndexDaily daily = dailyById.get(new MarketIndexDaily.Id(
                        snapshot.getMarketType().name(),
                        snapshot.getSnapshotTime().toLocalDate()));
                if (daily == null || snapshot.isUnchanged() == false) {
                    continue;
                }
                BigDecimal before = snapshot.getIndexValue();
                snapshot.replaceWithOpening(daily.getOpenValue());
                changes.add(new OpeningChange(
                        snapshot.getMarketType(),
                        snapshot.getSnapshotTime(),
                        before,
                        snapshot.getIndexValue(),
                        snapshot.getChangeRate()));
            }
            if (apply == false) {
                status.setRollbackOnly();
            }
            return changes;
        });
    }

    public record OpeningChange(
            Market market, LocalDateTime snapshotTime, BigDecimal before, BigDecimal after, BigDecimal changeRate) {}
}
