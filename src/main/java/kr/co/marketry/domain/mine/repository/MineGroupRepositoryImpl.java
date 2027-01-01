package kr.co.marketry.domain.mine.repository;

import static kr.co.marketry.domain.mine.entity.QMineGroup.mineGroup;

import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.LocalDateTime;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.ProtectedGroup;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class MineGroupRepositoryImpl implements MineGroupRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public LocalDateTime findLatestEditedAt(Long userId, ClassificationMarket market) {
        return queryFactory
                .select(mineGroup.updatedAt.max())
                .from(mineGroup)
                .where(
                        mineGroup.userId.eq(userId),
                        mineGroup.market.eq(market),
                        mineGroup.updatedAt.gt(mineGroup.createdAt))
                .fetchOne();
    }

    @Override
    public void markEdited(Long userId, ClassificationMarket market) {
        queryFactory
                .update(mineGroup)
                .set(mineGroup.updatedAt, LocalDateTime.now(Zone.KST.zoneId()))
                .where(
                        mineGroup.userId.eq(userId),
                        mineGroup.market.eq(market),
                        mineGroup.parentId.isNull(),
                        mineGroup.name.eq(ProtectedGroup.UNCLASSIFIED.getGroupName()))
                .execute();
    }
}
