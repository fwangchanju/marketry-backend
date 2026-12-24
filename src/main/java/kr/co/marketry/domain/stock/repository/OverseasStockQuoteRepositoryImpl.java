package kr.co.marketry.domain.stock.repository;

import static kr.co.marketry.domain.stock.entity.QOverseasStockQuote.overseasStockQuote;

import com.querydsl.core.types.Projections;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.stock.dto.DayFlow;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class OverseasStockQuoteRepositoryImpl implements OverseasStockQuoteRepositoryCustom {
    private final JPAQueryFactory queryFactory;

    @Override
    public List<LocalDateTime> findSnapshotTimes(String market) {
        return queryFactory
                .select(overseasStockQuote.id.snapshotTime)
                .distinct()
                .from(overseasStockQuote)
                .where(overseasStockQuote.id.market.eq(market))
                .orderBy(overseasStockQuote.id.snapshotTime.asc())
                .fetch();
    }

    @Override
    public List<DayFlow.Point> findFlowPoints(String market, LocalDateTime from, LocalDateTime to) {
        return queryFactory
                .select(Projections.constructor(
                        DayFlow.Point.class,
                        overseasStockQuote.id.stockCode,
                        overseasStockQuote.id.snapshotTime,
                        overseasStockQuote.changeRate))
                .from(overseasStockQuote)
                .where(overseasStockQuote.id.market.eq(market), overseasStockQuote.id.snapshotTime.between(from, to))
                .fetch();
    }
}
