package kr.co.marketry.domain.mine.repository;

import static kr.co.marketry.domain.mine.entity.QMineSector.mineSector;

import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.LocalDateTime;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.ProtectedSector;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class MineSectorRepositoryImpl implements MineSectorRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public LocalDateTime findLatestEditedAt(Long userId, ClassificationMarket market) {
        return queryFactory
                .select(mineSector.updatedAt.max())
                .from(mineSector)
                .where(
                        mineSector.userId.eq(userId),
                        mineSector.market.eq(market),
                        mineSector.updatedAt.gt(mineSector.createdAt))
                .fetchOne();
    }

    @Override
    public void markEdited(Long userId, ClassificationMarket market) {
        queryFactory
                .update(mineSector)
                .set(mineSector.updatedAt, LocalDateTime.now(Zone.KST.zoneId()))
                .where(
                        mineSector.userId.eq(userId),
                        mineSector.market.eq(market),
                        mineSector.parentId.isNull(),
                        mineSector.name.eq(ProtectedSector.UNCLASSIFIED.getSectorName()))
                .execute();
    }
}
