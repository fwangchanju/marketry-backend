package kr.co.marketry.domain.mine.repository;

import static kr.co.marketry.domain.mine.entity.QMineGroup.mineGroup;
import static kr.co.marketry.domain.mine.entity.QMineStockGroup.mineStockGroup;

import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.mine.entity.MineGroup;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.ProtectedGroup;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class MineStockGroupRepositoryImpl implements MineStockGroupRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public void deleteByUserIdAndGroupIdIn(Long userId, List<Long> groupIds) {
        queryFactory
                .delete(mineStockGroup)
                .where(mineStockGroup.id.userId.eq(userId), mineStockGroup.groupId.in(groupIds))
                .execute();
    }

    @Override
    public void deleteAllOfUserInMarket(Long userId, ClassificationMarket market) {
        queryFactory
                .delete(mineStockGroup)
                .where(mineStockGroup.id.userId.eq(userId), mineStockGroup.market.eq(market))
                .execute();
    }

    @Override
    public LocalDateTime findLatestUpdatedAt(Long userId, ClassificationMarket market) {
        return queryFactory
                .select(mineStockGroup.updatedAt.max())
                .from(mineStockGroup)
                .join(mineGroup)
                .on(mineGroup.id.eq(mineStockGroup.groupId))
                .where(
                        mineStockGroup.id.userId.eq(userId),
                        mineStockGroup.market.eq(market),
                        isNotAutoAssignedNewListing(),
                        isNotInSuspendedGroup())
                .fetchOne();
    }

    // 평일 07:00 종목 정보 동기화가 새 종목을 모든 사용자의 "신규 상장" 업종에 자동으로 배정한다(생성 시각 = 수정 시각).
    // 일본·미국 지수 편입 종목도 서버가 켜질 때 "신규 편입" 업종에 같은 방식으로 넣는다(2026-12-06).
    // 사용자가 직접 바꾼 것이 아니므로 분류 업데이트 시각에서 뺀다. 사용자가 그 종목을 다른 업종으로 옮기면 수정 시각이 달라져 센다.
    private BooleanExpression isNotAutoAssignedNewListing() {
        return mineGroup
                .parentId
                .isNotNull()
                .or(mineGroup.name.notIn(MineGroup.NEW_LISTING_NAME, ProtectedGroup.NEW_INCLUSION.getGroupName()))
                .or(mineStockGroup.updatedAt.ne(mineStockGroup.createdAt));
    }

    // 거래 정지 업종에는 서버만 종목을 넣는다(사용자는 직접 못 넣는다). 그 업종의 행은 모두 자동 배정이라 분류 업데이트 시각에서 뺀다.
    private BooleanExpression isNotInSuspendedGroup() {
        return mineGroup.parentId.isNotNull().or(mineGroup.name.ne(ProtectedGroup.SUSPENDED.getGroupName()));
    }

    @Override
    public void deleteAllOfWithdrawnUser(Long userId) {
        queryFactory
                .delete(mineStockGroup)
                .where(mineStockGroup.id.userId.eq(userId))
                .execute();
    }
}
