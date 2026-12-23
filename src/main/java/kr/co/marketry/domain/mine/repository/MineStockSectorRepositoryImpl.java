package kr.co.marketry.domain.mine.repository;

import static kr.co.marketry.domain.mine.entity.QMineSector.mineSector;
import static kr.co.marketry.domain.mine.entity.QMineStockSector.mineStockSector;

import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.mine.entity.MineSector;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.ProtectedSector;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class MineStockSectorRepositoryImpl implements MineStockSectorRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public void deleteByUserIdAndSectorIdIn(Long userId, List<Long> sectorIds) {
        queryFactory
                .delete(mineStockSector)
                .where(mineStockSector.id.userId.eq(userId), mineStockSector.sectorId.in(sectorIds))
                .execute();
    }

    @Override
    public void deleteAllOfUserInMarket(Long userId, ClassificationMarket market) {
        queryFactory
                .delete(mineStockSector)
                .where(mineStockSector.id.userId.eq(userId), mineStockSector.market.eq(market))
                .execute();
    }

    @Override
    public LocalDateTime findLatestUpdatedAt(Long userId, ClassificationMarket market) {
        return queryFactory
                .select(mineStockSector.updatedAt.max())
                .from(mineStockSector)
                .join(mineSector)
                .on(mineSector.id.eq(mineStockSector.sectorId))
                .where(
                        mineStockSector.id.userId.eq(userId),
                        mineStockSector.market.eq(market),
                        isNotAutoAssignedNewListing(),
                        isNotInSuspendedSector())
                .fetchOne();
    }

    // 평일 07:00 종목 정보 동기화가 새 종목을 모든 사용자의 "신규 상장" 업종에 자동으로 배정한다(생성 시각 = 수정 시각).
    // 일본·미국 지수 편입 종목도 서버가 켜질 때 "신규 편입" 업종에 같은 방식으로 넣는다(2026-12-06).
    // 사용자가 직접 바꾼 것이 아니므로 분류 업데이트 시각에서 뺀다. 사용자가 그 종목을 다른 업종으로 옮기면 수정 시각이 달라져 센다.
    private BooleanExpression isNotAutoAssignedNewListing() {
        return mineSector
                .parentId
                .isNotNull()
                .or(mineSector.name.notIn(MineSector.NEW_LISTING_NAME, ProtectedSector.NEW_INCLUSION.getSectorName()))
                .or(mineStockSector.updatedAt.ne(mineStockSector.createdAt));
    }

    // 거래 정지 업종에는 서버만 종목을 넣는다(사용자는 직접 못 넣는다). 그 업종의 행은 모두 자동 배정이라 분류 업데이트 시각에서 뺀다.
    private BooleanExpression isNotInSuspendedSector() {
        return mineSector.parentId.isNotNull().or(mineSector.name.ne(ProtectedSector.SUSPENDED.getSectorName()));
    }

    @Override
    public void deleteAllOfWithdrawnUser(Long userId) {
        queryFactory
                .delete(mineStockSector)
                .where(mineStockSector.id.userId.eq(userId))
                .execute();
    }
}
