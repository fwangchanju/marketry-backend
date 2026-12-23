package kr.co.marketry.domain.mine.service;

import java.util.List;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.mine.dto.SnapshotItem;
import kr.co.marketry.domain.mine.entity.MineSector;
import kr.co.marketry.domain.mine.entity.MineSnapshot;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineSectorRepository;
import kr.co.marketry.domain.mine.repository.MineSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 로그인 사용자의 전체 내 기준 데이터 스냅샷을 관리한다. */
@Service
@Transactional
@RequiredArgsConstructor
public class MineSnapshotService {

    private final MineSnapshotRepository mineSnapshotRepository;
    private final MineSectorRepository mineSectorRepository;
    private final MineSectorTreeService mineSectorTreeService;

    @Transactional(readOnly = true)
    public List<SnapshotItem> getVersions(ClassificationMarket market) {
        Long userId = CurrentUser.requireId();
        return mineSnapshotRepository.findAllByUserIdAndMarketOrderByCreatedAtDesc(userId, market).stream()
                .filter(snapshot -> mineSectorTreeService.isCurrentSnapshotFormat(snapshot.getSnapshotJson()))
                .map(this::toItem)
                .toList();
    }

    @Transactional(readOnly = true)
    public SnapshotItem currentVersion(ClassificationMarket market) {
        Long userId = CurrentUser.requireId();
        Long snapshotId = mineSectorRepository
                .findFirstByUserIdAndMarketOrderByIdAsc(userId, market)
                .map(MineSector::getSnapshotId)
                .orElse(null);
        if (snapshotId == null) {
            return null;
        }
        return mineSnapshotRepository
                .findByIdAndUserIdAndMarket(snapshotId, userId, market)
                .filter(snapshot -> mineSectorTreeService.isCurrentSnapshotFormat(snapshot.getSnapshotJson()))
                .map(this::toItem)
                .orElse(null);
    }

    public SnapshotItem save(ClassificationMarket market, String label) {
        Long userId = CurrentUser.requireId();
        String snapshotJson = mineSectorTreeService.serializeCurrentSnapshot(userId, market);
        MineSnapshot saved = mineSnapshotRepository.save(MineSnapshot.create(userId, market, label, snapshotJson));
        tagLiveSectors(market, userId, saved.getId());
        return toItem(saved);
    }

    public SnapshotItem overwrite(ClassificationMarket market, Long snapshotId, String label) {
        Long userId = CurrentUser.requireId();
        MineSnapshot snapshot = findOwnedSnapshot(market, snapshotId, userId);
        if (!mineSectorTreeService.isCurrentSnapshotFormat(snapshot.getSnapshotJson())) {
            throw new BadRequestException(ErrorCode.SNAPSHOT_FORMAT_UNSUPPORTED);
        }
        String snapshotJson = mineSectorTreeService.serializeCurrentSnapshot(userId, market);
        snapshot.overwrite(label, snapshotJson);
        tagLiveSectors(market, userId, snapshotId);
        return toItem(snapshot);
    }

    public void restore(ClassificationMarket market, Long snapshotId) {
        Long userId = CurrentUser.requireId();
        MineSnapshot snapshot = findOwnedSnapshot(market, snapshotId, userId);
        if (!mineSectorTreeService.isCurrentSnapshotFormat(snapshot.getSnapshotJson())) {
            throw new BadRequestException(ErrorCode.SNAPSHOT_FORMAT_UNSUPPORTED);
        }
        mineSectorTreeService.restore(snapshot.getSnapshotJson(), userId, market, snapshotId);
    }

    public void delete(ClassificationMarket market, Long snapshotId) {
        Long userId = CurrentUser.requireId();
        findOwnedSnapshot(market, snapshotId, userId);
        mineSnapshotRepository.deleteByIdAndUserIdAndMarket(snapshotId, userId, market);
    }

    private MineSnapshot findOwnedSnapshot(ClassificationMarket market, Long snapshotId, Long userId) {
        return mineSnapshotRepository
                .findByIdAndUserIdAndMarket(snapshotId, userId, market)
                .orElseThrow(() -> new NotFoundException(ErrorCode.SNAPSHOT_NOT_FOUND, snapshotId));
    }

    private void tagLiveSectors(ClassificationMarket market, Long userId, Long snapshotId) {
        mineSectorRepository.findAllByUserIdAndMarket(userId, market).forEach(sector -> sector.tagSnapshot(snapshotId));
    }

    private SnapshotItem toItem(MineSnapshot snapshot) {
        return new SnapshotItem(
                snapshot.getId(), snapshot.getLabel(), snapshot.getCreatedAt(), snapshot.getUpdatedAt());
    }
}
