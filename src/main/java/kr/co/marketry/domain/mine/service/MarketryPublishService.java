package kr.co.marketry.domain.mine.service;

import java.util.List;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.mine.dto.SnapshotItem;
import kr.co.marketry.domain.mine.entity.MineSnapshot;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineSnapshotRepository;
import kr.co.marketry.domain.notification.properties.MarketryProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 운영자의 분류를 MARKETRY 고정본(발행 사용자의 분류 데이터)으로 올리고, 이전 버전으로 되돌린다. */
@Service
@Transactional
@RequiredArgsConstructor
public class MarketryPublishService {

    private final MineSnapshotRepository mineSnapshotRepository;
    private final MineSectorTreeService mineSectorTreeService;
    private final MarketryProperties marketryProperties;

    /** 호출한 운영자의 분류(약칭 포함)를 새 고정본 버전으로 저장하고 발행 사용자의 분류 데이터를 그 내용으로 바꾼다. 운영자 본인 데이터는 읽기만 한다. */
    public SnapshotItem publish(ClassificationMarket market, String label) {
        Long adminId = CurrentUser.requireId();
        Long publishedUserId = marketryProperties.publishedUserId();
        String snapshotJson = mineSectorTreeService.serializeCurrentSnapshot(adminId, market);
        MineSnapshot saved =
                mineSnapshotRepository.save(MineSnapshot.create(publishedUserId, market, label, snapshotJson));
        mineSectorTreeService.restore(snapshotJson, publishedUserId, market, saved.getId());
        return toItem(saved);
    }

    @Transactional(readOnly = true)
    public List<SnapshotItem> getVersions(ClassificationMarket market) {
        return mineSnapshotRepository
                .findAllByUserIdAndMarketOrderByCreatedAtDesc(marketryProperties.publishedUserId(), market)
                .stream()
                .filter(snapshot -> mineSectorTreeService.isCurrentSnapshotFormat(snapshot.getSnapshotJson()))
                .map(this::toItem)
                .toList();
    }

    public void restoreVersion(ClassificationMarket market, Long snapshotId) {
        Long publishedUserId = marketryProperties.publishedUserId();
        MineSnapshot snapshot = mineSnapshotRepository
                .findByIdAndUserIdAndMarket(snapshotId, publishedUserId, market)
                .orElseThrow(() -> new NotFoundException(ErrorCode.SNAPSHOT_NOT_FOUND, snapshotId));
        if (!mineSectorTreeService.isCurrentSnapshotFormat(snapshot.getSnapshotJson())) {
            throw new BadRequestException(ErrorCode.SNAPSHOT_FORMAT_UNSUPPORTED);
        }
        mineSectorTreeService.restore(snapshot.getSnapshotJson(), publishedUserId, market, snapshotId);
    }

    private SnapshotItem toItem(MineSnapshot snapshot) {
        return new SnapshotItem(
                snapshot.getId(), snapshot.getLabel(), snapshot.getCreatedAt(), snapshot.getUpdatedAt());
    }
}
