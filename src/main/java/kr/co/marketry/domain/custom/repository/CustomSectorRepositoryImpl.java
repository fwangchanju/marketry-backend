package kr.co.marketry.domain.custom.repository;

import static kr.co.marketry.domain.custom.entity.QCustomSector.customSector;

import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.LocalDateTime;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import kr.co.marketry.domain.custom.enums.ProtectedSector;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class CustomSectorRepositoryImpl implements CustomSectorRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public LocalDateTime findLatestEditedAt(Long userId, ClassificationMarket market) {
        return queryFactory
                .select(customSector.updatedAt.max())
                .from(customSector)
                .where(
                        customSector.userId.eq(userId),
                        customSector.market.eq(market),
                        customSector.updatedAt.gt(customSector.createdAt))
                .fetchOne();
    }

    @Override
    public void markEdited(Long userId, ClassificationMarket market) {
        queryFactory
                .update(customSector)
                .set(customSector.updatedAt, LocalDateTime.now(Zone.KST.zoneId()))
                .where(
                        customSector.userId.eq(userId),
                        customSector.market.eq(market),
                        customSector.parentId.isNull(),
                        customSector.name.eq(ProtectedSector.UNCLASSIFIED.getSectorName()))
                .execute();
    }
}
