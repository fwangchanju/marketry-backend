package kr.co.marketry.domain.custom.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ConflictException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.custom.dto.BulkAssignResponse;
import kr.co.marketry.domain.custom.dto.ClassificationUploadRequest;
import kr.co.marketry.domain.custom.dto.ClassificationUploadResponse;
import kr.co.marketry.domain.custom.dto.StockSectorListItem;
import kr.co.marketry.domain.custom.entity.CustomSector;
import kr.co.marketry.domain.custom.entity.CustomStockAlias;
import kr.co.marketry.domain.custom.entity.CustomStockAliasId;
import kr.co.marketry.domain.custom.entity.CustomStockSector;
import kr.co.marketry.domain.custom.entity.CustomValueTierThreshold;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import kr.co.marketry.domain.custom.enums.ProtectedSector;
import kr.co.marketry.domain.custom.repository.CustomSectorRepository;
import kr.co.marketry.domain.custom.repository.CustomStockAliasRepository;
import kr.co.marketry.domain.custom.repository.CustomStockSectorRepository;
import kr.co.marketry.domain.stock.entity.SectorPriceSnapshot;
import kr.co.marketry.domain.stock.entity.StockInfo;
import kr.co.marketry.domain.stock.service.SectorPriceSnapshotService;
import kr.co.marketry.domain.stock.service.StockIndustryNameResolver;
import kr.co.marketry.domain.stock.service.StockInfoCacheService;
import kr.co.marketry.domain.view.dto.SnapshotResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 로그인 사용자의 종목 배정과 별칭을 관리한다. */
@Service
@Transactional
@RequiredArgsConstructor
public class CustomStockSectorService {

    private static final int MAX_UPLOADS_PER_HOUR = 3;
    private static final int MAX_UPLOAD_STOCKS = 10_000;
    private static final int MAX_UPLOAD_USERS_IN_CACHE = 100_000;
    private static final int MAX_SECTOR_DEPTH = 3;
    private static final Duration UPLOAD_WINDOW = Duration.ofHours(1);

    private final CustomStockSectorRepository customStockSectorRepository;
    private final CustomStockAliasRepository customStockAliasRepository;
    private final CustomSectorRepository customSectorRepository;
    private final StockInfoCacheService stockInfoCacheService;
    private final ClassifiableStocks classifiableStocks;
    private final SectorPriceSnapshotService sectorPriceSnapshotService;
    private final CustomValueTierThresholdService customValueTierThresholdService;
    private final StockIndustryNameResolver stockIndustryNameResolver;
    private final JdbcTemplate jdbcTemplate;
    private final ProtectedSectorService protectedSectorService;
    private final SuspendedStockClassificationService suspendedStockClassificationService;
    private final Cache<Long, ArrayDeque<Long>> classificationUploadAttempts = Caffeine.newBuilder()
            .expireAfterAccess(UPLOAD_WINDOW)
            .maximumSize(MAX_UPLOAD_USERS_IN_CACHE)
            .build();

    public void assign(ClassificationMarket market, String stockCode, Long sectorId) {
        Long userId = CurrentUser.requireId();
        requireClassifiable(market, stockCode);
        requireNotSuspendedSector(requireOwnedSector(market, sectorId, userId));
        requireNotLocked(market, userId, stockCode);
        // ON CONFLICT ... DO UPDATE upsert — JPQL/QueryDSL에 없는 문법이라 JdbcTemplate으로 직접 쓴다.
        jdbcTemplate.update("""
                INSERT INTO custom_stock_sector (user_id, market, stock_code, sector_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                ON CONFLICT (user_id, stock_code)
                DO UPDATE SET sector_id = EXCLUDED.sector_id, updated_at = CURRENT_TIMESTAMP
                """, userId, market.name(), market.toStoredStockCode(stockCode), sectorId);
        jdbcTemplate.update(
                "UPDATE users SET first_custom_classification_at = CURRENT_TIMESTAMP WHERE id = ? AND first_custom_classification_at IS NULL",
                userId);
    }

    /** 요청에 있는 유효 종목은 배정 행 유무와 관계없이 upsert한다. */
    public BulkAssignResponse bulkAssign(ClassificationMarket market, List<String> stockCodes, Long sectorId) {
        Long userId = CurrentUser.requireId();
        requireNotSuspendedSector(requireOwnedSector(market, sectorId, userId));
        Set<String> remaining = new LinkedHashSet<>(stockCodes);
        // 거래 정지 종목은 옮길 수 없어 반영하지 않은 종목으로 돌려준다.
        Set<String> lockedStockCodes = findLockedStockCodes(market, userId, remaining);
        List<String> validStockCodes = remaining.stream()
                .filter(stockCode -> !lockedStockCodes.contains(stockCode))
                .filter(stockCode -> classifiableStocks.canClassify(market, stockCode))
                .toList();
        remaining.removeAll(validStockCodes);

        if (!validStockCodes.isEmpty()) {
            // ON CONFLICT ... DO UPDATE upsert — 위와 동일한 이유로 배치 처리도 JdbcTemplate을 쓴다.
            jdbcTemplate.batchUpdate("""
                    INSERT INTO custom_stock_sector (user_id, market, stock_code, sector_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    ON CONFLICT (user_id, stock_code)
                    DO UPDATE SET sector_id = EXCLUDED.sector_id, updated_at = CURRENT_TIMESTAMP
                    """, validStockCodes, validStockCodes.size(), (statement, stockCode) -> {
                statement.setLong(1, userId);
                statement.setString(2, market.name());
                statement.setString(3, market.toStoredStockCode(stockCode));
                statement.setLong(4, sectorId);
            });
            jdbcTemplate.update(
                    "UPDATE users SET first_custom_classification_at = CURRENT_TIMESTAMP WHERE id = ? AND first_custom_classification_at IS NULL",
                    userId);
        }
        return new BulkAssignResponse(new ArrayList<>(remaining), sectorId);
    }

    /**
     * 종목을 내 기준 분류에서 뺀다(대분류 "(없음)"). 배정 행을 지우므로 표에는 "-"로, 내 기준 지도에는 나오지 않는다.
     * 미분류로 옮기는 것과 다르다 — 미분류는 지도에 "미분류" 칸으로 나온다. 거래 정지 종목은 옮길 수 없어 거절한다.
     */
    public void unassign(ClassificationMarket market, String stockCode) {
        Long userId = CurrentUser.requireId();
        requireNotLocked(market, userId, stockCode);
        if (customStockSectorRepository.deleteByIdUserIdAndMarketAndIdStockCodeIn(
                        userId, market, List.of(market.toStoredStockCode(stockCode)))
                > 0) {
            // 지운 배정은 시각을 남기지 못하므로 "마지막 수정 시각"을 따로 올린다.
            customSectorRepository.markEdited(userId, market);
        }
    }

    /** 여러 종목을 한 번에 분류에서 뺀다. 거래 정지 종목은 빼지 않고 반영하지 않은 종목으로 돌려준다. */
    public BulkAssignResponse bulkUnassign(ClassificationMarket market, List<String> stockCodes) {
        Long userId = CurrentUser.requireId();
        Set<String> lockedStockCodes = findLockedStockCodes(market, userId, stockCodes);
        List<String> removable = stockCodes.stream()
                .filter(stockCode -> !lockedStockCodes.contains(stockCode))
                .map(market::toStoredStockCode)
                .distinct()
                .toList();
        if (!removable.isEmpty()
                && customStockSectorRepository.deleteByIdUserIdAndMarketAndIdStockCodeIn(userId, market, removable)
                        > 0) {
            customSectorRepository.markEdited(userId, market);
        }
        return new BulkAssignResponse(new ArrayList<>(lockedStockCodes), null);
    }

    public ClassificationUploadResponse uploadClassification(
            ClassificationMarket market, ClassificationUploadRequest request) {
        Long userId = CurrentUser.requireId();
        recordClassificationUpload(userId);

        int requestedStockCount = request.assignments().stream()
                .mapToInt(assignment -> assignment.stockCodes().size())
                .sum();
        if (requestedStockCount > MAX_UPLOAD_STOCKS) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, "업로드 종목 수가 허용 범위를 초과했습니다.");
        }

        List<CustomSector> sectors = customSectorRepository.findAllByUserIdAndMarket(userId, market);
        Map<Long, CustomSector> sectorById =
                sectors.stream().collect(Collectors.toMap(CustomSector::getId, Function.identity()));
        Map<List<String>, CustomSector> sectorByPath = new HashMap<>();
        Map<String, List<String>> pathByName = new HashMap<>();
        for (CustomSector sector : sectors) {
            List<String> path = findSectorPath(sector, sectorById);
            sectorByPath.put(path, sector);
            pathByName.put(sector.getName(), path);
        }

        Set<String> seenStockCodes = new HashSet<>();
        Set<String> failedStockCodes = new LinkedHashSet<>();
        List<ClassificationUploadResponse.AppliedAssignment> appliedAssignments = new ArrayList<>();
        List<UploadAssignmentRow> assignmentRows = new ArrayList<>();
        int createdSectorCount = 0;
        // 거래 정지 종목은 옮길 수 없어서 업로드에서도 반영하지 않은 종목으로 돌려준다.
        Set<String> lockedStockCodes = findLockedStockCodes(
                market,
                userId,
                request.assignments().stream()
                        .flatMap(assignment -> assignment.stockCodes().stream())
                        .collect(Collectors.toSet()));

        for (ClassificationUploadRequest.Assignment assignment : request.assignments()) {
            List<String> path = assignment.path().stream().map(String::trim).toList();
            if (path.isEmpty() || path.size() > MAX_SECTOR_DEPTH) {
                throw new BadRequestException(ErrorCode.INVALID_INPUT, "그룹 경로는 1~3단계여야 합니다.");
            }
            // 거래 정지 업종에는 서버가 정지 종목만 자동으로 넣는다. 내려받은 엑셀에는 이 업종이 들어 있으니, 요청을 거절하지 않고
            // 그 줄의 종목만 반영하지 않은 종목으로 돌려준다(나머지 줄은 정상 적용).
            boolean autoOnlySector = market.locksSuspendedStocks()
                    && ProtectedSector.SUSPENDED.getSectorName().equals(path.get(0));

            List<String> validStockCodes = new ArrayList<>();
            for (String stockCode : assignment.stockCodes()) {
                if (!seenStockCodes.add(stockCode)) {
                    throw new BadRequestException(ErrorCode.INVALID_INPUT, "종목 코드가 중복되어 있습니다.");
                }
                if (!classifiableStocks.canClassify(market, stockCode)
                        || lockedStockCodes.contains(stockCode)
                        || autoOnlySector) {
                    failedStockCodes.add(stockCode);
                } else {
                    validStockCodes.add(stockCode);
                }
            }
            if (validStockCodes.isEmpty()) {
                continue;
            }

            CustomSector sector = null;
            for (int depth = 1; depth <= path.size(); depth++) {
                List<String> partialPath = List.copyOf(path.subList(0, depth));
                sector = sectorByPath.get(partialPath);
                if (sector != null) {
                    continue;
                }

                String name = partialPath.get(partialPath.size() - 1);
                // 보호 업종 이름은 그 시장에 처음부터 있는 대분류로만 쓸 수 있다 — 하위 업종이나 그 시장에 없는 보호 업종으로 만들려는 업로드는 거절한다.
                if (market.isReservedName(name) && (depth > 1 || !market.isProtectedName(name))) {
                    throw new BadRequestException(ErrorCode.SECTOR_NAME_RESERVED, name);
                }
                if (pathByName.containsKey(name)) {
                    throw new BadRequestException(ErrorCode.SECTOR_NAME_DUPLICATE, name);
                }
                if (depth == 1) {
                    sector = CustomSector.createParent(userId, market, name);
                } else {
                    CustomSector parent = sectorByPath.get(List.copyOf(path.subList(0, depth - 1)));
                    if (parent == null) {
                        throw new BadRequestException(ErrorCode.INVALID_INPUT, "상위 그룹을 찾을 수 없습니다.");
                    }
                    sector = CustomSector.createChild(userId, name, parent);
                }
                sector = customSectorRepository.save(sector);
                sectorByPath.put(partialPath, sector);
                pathByName.put(name, partialPath);
                createdSectorCount++;
            }

            Long sectorId = sector.getId();
            appliedAssignments.add(
                    new ClassificationUploadResponse.AppliedAssignment(path, sectorId, List.copyOf(validStockCodes)));
            validStockCodes.forEach(stockCode -> assignmentRows.add(new UploadAssignmentRow(stockCode, sectorId)));
        }

        if (!assignmentRows.isEmpty()) {
            jdbcTemplate.batchUpdate("""
                    INSERT INTO custom_stock_sector (user_id, market, stock_code, sector_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    ON CONFLICT (user_id, stock_code)
                    DO UPDATE SET sector_id = EXCLUDED.sector_id, updated_at = CURRENT_TIMESTAMP
                    """, assignmentRows, assignmentRows.size(), (statement, assignment) -> {
                statement.setLong(1, userId);
                statement.setString(2, market.name());
                statement.setString(3, market.toStoredStockCode(assignment.stockCode()));
                statement.setLong(4, assignment.sectorId());
            });
            jdbcTemplate.update(
                    "UPDATE users SET first_custom_classification_at = CURRENT_TIMESTAMP WHERE id = ? AND first_custom_classification_at IS NULL",
                    userId);
        }
        protectedSectorService.ensureForUser(userId, market);
        if (market.locksSuspendedStocks()) {
            suspendedStockClassificationService.applyCurrentExclusionsToUser(userId);
        }
        return new ClassificationUploadResponse(createdSectorCount, appliedAssignments, List.copyOf(failedStockCodes));
    }

    /** 별칭은 custom_stock_alias에만 저장한다. */
    public void updateAlias(String stockCode, String alias) {
        Long userId = CurrentUser.requireId();
        requireClassifiable(ClassificationMarket.KOREA, stockCode);
        CustomStockAliasId id = new CustomStockAliasId(userId, stockCode);
        if (alias == null || alias.isBlank()) {
            customStockAliasRepository.deleteById(id);
            return;
        }
        // ON CONFLICT ... DO UPDATE upsert — JPQL/QueryDSL에 없는 문법이라 JdbcTemplate으로 직접 쓴다.
        jdbcTemplate.update("""
                INSERT INTO custom_stock_alias (user_id, stock_code, alias, created_at, updated_at)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                ON CONFLICT (user_id, stock_code)
                DO UPDATE SET alias = EXCLUDED.alias, updated_at = CURRENT_TIMESTAMP
                """, userId, stockCode, alias);
    }

    /** 종목마다 배정된 업종 번호. 종목 이름·시세는 화면이 시장별로 따로 받는다. */
    @Transactional(readOnly = true)
    public Map<String, Long> getAssignments(ClassificationMarket market) {
        return customStockSectorRepository.findAllByIdUserIdAndMarket(CurrentUser.requireId(), market).stream()
                .collect(Collectors.toMap(CustomStockSector::getStockCode, CustomStockSector::getSectorId));
    }

    @Transactional(readOnly = true)
    public SnapshotResponse<StockSectorListItem> getStockSectors() {
        Long userId = CurrentUser.requireId();
        Map<Long, CustomSector> sectorById =
                customSectorRepository.findAllByUserIdAndMarket(userId, ClassificationMarket.KOREA).stream()
                        .collect(Collectors.toMap(CustomSector::getId, Function.identity()));
        Map<String, CustomStockSector> assignmentByStockCode =
                customStockSectorRepository.findAllByIdUserIdAndMarket(userId, ClassificationMarket.KOREA).stream()
                        .collect(Collectors.toMap(CustomStockSector::getStockCode, Function.identity()));
        Map<String, String> aliasByStockCode = customStockAliasRepository.findAllByIdUserId(userId).stream()
                .collect(Collectors.toMap(CustomStockAlias::getStockCode, CustomStockAlias::getAlias));
        List<StockInfo> activeStocks = stockInfoCacheService.getCache().values().stream()
                .filter(StockInfo::isActiveAndOrdinary)
                .toList();
        Map<String, String> industryNameByStockCode = stockIndustryNameResolver.resolve(activeStocks);
        Map<String, SectorPriceSnapshot> latestPriceByStockCode =
                sectorPriceSnapshotService.findLatestPriceByStockCode();
        List<CustomValueTierThreshold> sortedTiers = customValueTierThresholdService.findAllSortedAscending();

        List<StockSectorListItem> items = activeStocks.stream()
                .map(stock -> toStockSectorListItem(
                        stock,
                        assignmentByStockCode.get(stock.getStockCode()),
                        aliasByStockCode.get(stock.getStockCode()),
                        sectorById,
                        industryNameByStockCode,
                        latestPriceByStockCode,
                        sortedTiers))
                .toList();

        LocalDateTime snapshotTime = latestPriceByStockCode.values().stream()
                .findFirst()
                .map(SectorPriceSnapshot::getSnapshotTime)
                .orElse(null);
        return new SnapshotResponse<>(snapshotTime, items);
    }

    private StockSectorListItem toStockSectorListItem(
            StockInfo stock,
            CustomStockSector assignment,
            String alias,
            Map<Long, CustomSector> sectorById,
            Map<String, String> industryNameByStockCode,
            Map<String, SectorPriceSnapshot> latestPriceByStockCode,
            List<CustomValueTierThreshold> sortedTiers) {
        CustomSector sector = assignment == null ? null : sectorById.get(assignment.getSectorId());
        CustomSector parent = sector == null || sector.hasNoParent() ? null : sectorById.get(sector.getParentId());
        SectorPriceSnapshot priceSnapshot = latestPriceByStockCode.get(stock.getStockCode());
        BigDecimal totalMarketValue = null;
        String marketValueTier = null;
        if (priceSnapshot != null) {
            BigDecimal listCount = BigDecimal.valueOf(stock.getListCount());
            totalMarketValue = priceSnapshot.getCurrentPrice().multiply(listCount);
            // 구간은 지도와 같게 전일 종가 기준 시가총액으로 정한다. 표에 보이는 시가총액은 지금 값 그대로다.
            BigDecimal changeValue = priceSnapshot.getChangeValue();
            BigDecimal lastPrice =
                    changeValue == null ? null : priceSnapshot.getCurrentPrice().subtract(changeValue);
            marketValueTier = customValueTierThresholdService.resolveTier(
                    sortedTiers,
                    CustomValueTierThresholdService.baseMarketValue(lastPrice, listCount, totalMarketValue));
        }
        return new StockSectorListItem(
                stock.getStockCode(),
                stock.getMarketType(),
                stock.getStockName(),
                stock.isNxtEnabled(),
                alias,
                totalMarketValue,
                marketValueTier,
                industryNameByStockCode.get(stock.getStockCode()),
                parent == null ? null : parent.getName(),
                sector == null ? null : sector.getName(),
                sector == null ? null : sector.getId());
    }

    private CustomSector requireOwnedSector(ClassificationMarket market, Long sectorId, Long userId) {
        return customSectorRepository
                .findByIdAndUserIdAndMarket(sectorId, userId, market)
                .orElseThrow(() -> new NotFoundException(ErrorCode.SECTOR_NOT_FOUND, sectorId));
    }

    /** 거래 정지 업종에는 서버가 거래 정지 종목만 자동으로 넣는다 — 사용자(운영자 포함)가 직접 넣을 수 없다. */
    private void requireNotSuspendedSector(CustomSector sector) {
        if (sector.isSuspended()) {
            throw new ConflictException(ErrorCode.SECTOR_SUSPENDED_AUTO_ONLY, sector.getId());
        }
    }

    /** 지금 거래 정지인 종목(거래 정지 업종에 있는 종목)은 다른 업종으로 옮기거나 해제할 수 없다. */
    private void requireNotLocked(ClassificationMarket market, Long userId, String stockCode) {
        if (!findLockedStockCodes(market, userId, List.of(stockCode)).isEmpty()) {
            throw new ConflictException(ErrorCode.STOCK_SUSPENDED_LOCKED, stockCode);
        }
    }

    private Set<String> findLockedStockCodes(ClassificationMarket market, Long userId, Collection<String> stockCodes) {
        return market.locksSuspendedStocks()
                ? suspendedStockClassificationService.findLockedStockCodes(userId, stockCodes)
                : Set.of();
    }

    private void requireClassifiable(ClassificationMarket market, String stockCode) {
        if (!classifiableStocks.canClassify(market, stockCode)) {
            throw new NotFoundException(ErrorCode.STOCK_SECTOR_NOT_FOUND, stockCode);
        }
    }

    private void recordClassificationUpload(Long userId) {
        ArrayDeque<Long> attempts = classificationUploadAttempts.get(userId, ignored -> new ArrayDeque<>());
        long now = System.nanoTime();
        long windowNanos = UPLOAD_WINDOW.toNanos();
        synchronized (attempts) {
            while (!attempts.isEmpty() && now - attempts.peekFirst() >= windowNanos) {
                attempts.removeFirst();
            }
            if (attempts.size() >= MAX_UPLOADS_PER_HOUR) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "업로드는 1시간에 3회까지 가능합니다.");
            }
            attempts.addLast(now);
        }
    }

    private List<String> findSectorPath(CustomSector sector, Map<Long, CustomSector> sectorById) {
        List<String> path = new ArrayList<>();
        CustomSector current = sector;
        while (current != null) {
            path.add(0, current.getName());
            current = current.getParentId() == null ? null : sectorById.get(current.getParentId());
        }
        return List.copyOf(path);
    }

    private record UploadAssignmentRow(String stockCode, Long sectorId) {}
}
