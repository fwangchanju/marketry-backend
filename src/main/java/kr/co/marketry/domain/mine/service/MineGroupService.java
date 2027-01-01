package kr.co.marketry.domain.mine.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.co.marketry.common.exception.ConflictException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.mine.dto.GroupDeletePreview;
import kr.co.marketry.domain.mine.dto.GroupItem;
import kr.co.marketry.domain.mine.entity.MineGroup;
import kr.co.marketry.domain.mine.entity.MineStockGroup;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.GroupDeleteBlockReason;
import kr.co.marketry.domain.mine.repository.MineGroupRepository;
import kr.co.marketry.domain.mine.repository.MineStockGroupRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 그룹 추가/삭제/재부모화. 항상 라이브(현재 표시 중인) 트리만을 대상으로 한다. */
@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class MineGroupService {

    // 대분류 0, 중분류 1, 소분류 2. 화면도 여기까지만 만들 수 있다.
    private static final int MAX_DEPTH = 2;

    private final MineGroupRepository mineGroupRepository;
    private final MineStockGroupRepository mineStockGroupRepository;
    private final ProtectedGroupService protectedGroupService;
    private final SuspendedStockClassificationService suspendedStockClassificationService;

    @Transactional(readOnly = true)
    public List<GroupItem> getGroups(ClassificationMarket market) {
        return findAllGroups(CurrentUser.requireId(), market).stream()
                .map(this::toItem)
                .toList();
    }

    /** 이 시장의 내 기준을 마지막으로 고친 시각(설정창 맨 아래). 업종과 종목 배정 중 늦은 쪽이다. */
    @Transactional(readOnly = true)
    public LocalDateTime findEditedAt(ClassificationMarket market) {
        Long userId = CurrentUser.requireId();
        LocalDateTime groupEditedAt = mineGroupRepository.findLatestEditedAt(userId, market);
        LocalDateTime assignmentUpdatedAt = mineStockGroupRepository.findLatestUpdatedAt(userId, market);
        if (groupEditedAt == null) {
            return assignmentUpdatedAt;
        }
        return assignmentUpdatedAt != null && assignmentUpdatedAt.isAfter(groupEditedAt)
                ? assignmentUpdatedAt
                : groupEditedAt;
    }

    public void reset(ClassificationMarket market) {
        Long userId = CurrentUser.requireId();
        mineStockGroupRepository.deleteAllOfUserInMarket(userId, market);
        mineGroupRepository.deleteAllOfUserInMarket(userId, market);
        protectedGroupService.ensureForUser(userId, market);
        // 초기화로 지워진 배정 중 지금 거래 정지인 종목은 다시 거래 정지 업종에 놓는다.
        if (market.locksSuspendedStocks()) {
            suspendedStockClassificationService.applyCurrentExclusionsToUser(userId);
        }
    }

    public GroupItem createParent(ClassificationMarket market, String name) {
        Long userId = CurrentUser.requireId();
        requireNotReservedName(market, name);
        if (mineGroupRepository.existsByUserIdAndMarketAndName(userId, market, name)) {
            throw new ConflictException(ErrorCode.GROUP_NAME_DUPLICATE, name);
        }
        MineGroup group = MineGroup.createParent(userId, market, name);
        return toItem(mineGroupRepository.save(group));
    }

    public GroupItem createChild(ClassificationMarket market, String name, Long parentId) {
        Long userId = CurrentUser.requireId();
        requireNotReservedName(market, name);
        if (mineGroupRepository.existsByUserIdAndMarketAndName(userId, market, name)) {
            throw new ConflictException(ErrorCode.GROUP_NAME_DUPLICATE, name);
        }
        MineGroup parent = mineGroupRepository
                .findByIdAndUserIdAndMarket(parentId, userId, market)
                .orElseThrow(() -> new NotFoundException(ErrorCode.GROUP_NOT_FOUND, parentId));
        requireNotProtected(parent);
        if (parent.getDepth() >= MAX_DEPTH) {
            throw new ConflictException(ErrorCode.GROUP_DEPTH_EXCEEDED, parentId);
        }
        MineGroup group = MineGroup.createChild(userId, name, parent);
        return toItem(mineGroupRepository.save(group));
    }

    public void exclude(ClassificationMarket market, Long groupId) {
        MineGroup target = findOwnedGroup(market, groupId, CurrentUser.requireId());
        target.exclude();
    }

    public void include(ClassificationMarket market, Long groupId) {
        MineGroup target = findOwnedGroup(market, groupId, CurrentUser.requireId());
        target.include();
    }

    public void rename(ClassificationMarket market, Long groupId, String name) {
        Long userId = CurrentUser.requireId();
        MineGroup target = findOwnedGroup(market, groupId, userId);
        requireNotProtected(target);
        if (target.getName().equals(name)) {
            return;
        }
        requireNotReservedName(market, name);
        if (mineGroupRepository.existsByUserIdAndMarketAndName(userId, market, name)) {
            throw new ConflictException(ErrorCode.GROUP_NAME_DUPLICATE, name);
        }
        target.rename(name);
    }

    /** groupId를 newParentId의 자식으로 옮긴다. newParentId가 null이면 최상위(루트)로 옮긴다.
     * newParentId가 groupId 자신이거나 그 하위 그룹이면 순환 구조가 되므로 409로 막는다.
     * 하위 그룹 전체는 depth 변화량만큼 함께 갱신한다. */
    public void reparent(ClassificationMarket market, Long groupId, Long newParentId) {
        GroupMaps maps = getGroupMaps(market);
        Map<Long, MineGroup> groupById = maps.groupById();
        Map<Long, List<MineGroup>> groupByParentId = maps.groupByParentId();
        MineGroup target = findGroup(groupId, groupById);
        requireNotProtected(target);

        List<Long> subGroupIds = collectSubGroupIds(groupId, groupByParentId);
        if (subGroupIds.contains(newParentId)) {
            throw new ConflictException(ErrorCode.GROUP_CIRCULAR_REFERENCE, groupId, newParentId);
        }

        int newDepth = 0;
        if (newParentId != null) {
            MineGroup newParent = findGroup(newParentId, groupById);
            requireNotProtected(newParent);
            newDepth = newParent.getDepth() + 1;
        }
        int depthDifference = newDepth - target.getDepth();
        // 하위 그룹까지 함께 내려가므로 가장 깊은 하위 그룹을 기준으로 본다.
        boolean exceedsMaxDepth = depthDifference > 0
                && subGroupIds.stream()
                        .map(groupById::get)
                        .anyMatch(group -> group.getDepth() + depthDifference > MAX_DEPTH);
        if (exceedsMaxDepth) {
            throw new ConflictException(ErrorCode.GROUP_DEPTH_EXCEEDED, groupId, newParentId);
        }
        target.changeParent(newParentId);

        // target을 포함한 하위 그룹 전체 depth를 depthDifference만큼 일괄 이동
        if (depthDifference != 0) {
            subGroupIds.stream()
                    .map(groupById::get)
                    .forEach(group -> group.changeDepth(group.getDepth() + depthDifference));
        }
    }

    @Transactional(readOnly = true)
    public GroupDeletePreview deletePreview(ClassificationMarket market, Long groupId) {
        Long userId = CurrentUser.requireId();
        GroupMaps maps = getGroupMaps(market);
        Map<Long, MineGroup> groupById = maps.groupById();
        MineGroup target = findGroup(groupId, groupById);
        if (target.isProtected()) {
            return GroupDeletePreview.blocked(target.getName(), GroupDeleteBlockReason.PROTECTED, List.of());
        }
        List<String> subGroupNames = findSubGroupNames(groupId, maps.groupByParentId());
        if (!subGroupNames.isEmpty()) {
            return GroupDeletePreview.blocked(target.getName(), GroupDeleteBlockReason.HAS_SUB_GROUPS, subGroupNames);
        }
        return GroupDeletePreview.deletable(
                target.getName(),
                mineStockGroupRepository
                        .findByIdUserIdAndGroupId(userId, groupId)
                        .size());
    }

    /**
     * 업종을 삭제하고 담긴 종목 전부(비활성·화면에 없는 종목 포함)를 내 기준 분류에서 뺀다(표에는 "-", 지도에는 안 나온다).
     * 예전에는 미분류로 옮겼다 — 2026-12-06 사용자 결정으로 바꿨다. 미분류는 사용자가 직접 넣은 종목만 남는다. 하위 업종이 있으면 삭제하지 않는다.
     * 미리보기에서 확인한 종목 수(expectedMoveCount)와 지금 옮길 종목 수를 비교해, 다르면 삭제하지 않고 다시 확인하게 한다.
     * 업종 행과 담긴 배정 행을 먼저 잠가 동시 변경을 줄이고, 그래도 겹치면 외래키 위반이 409로 바뀌어 다시 시도하게 된다.
     */
    public void delete(ClassificationMarket market, Long groupId, int expectedMoveCount) {
        Long userId = CurrentUser.requireId();
        GroupMaps maps = getGroupMaps(market);
        Map<Long, MineGroup> groupById = maps.groupById();
        MineGroup target = findGroup(groupId, groupById);
        requireNotProtected(target);
        if (!findSubGroupNames(groupId, maps.groupByParentId()).isEmpty()) {
            throw new ConflictException(ErrorCode.GROUP_HAS_SUB_GROUPS, groupId);
        }

        // 잠금만 필요해 결과는 쓰지 않는다. 동시 요청을 완전히 막지는 못한다 — 외래키가 커밋 시점에 검사돼 진 쪽이 409(GlobalExceptionHandler)로 끝난다.
        mineGroupRepository.findLockedByIdAndUserIdAndMarket(groupId, userId, market);
        List<MineStockGroup> assignments = mineStockGroupRepository.findLockedByIdUserIdAndGroupId(userId, groupId);
        if (expectedMoveCount != assignments.size()) {
            throw new ConflictException(ErrorCode.GROUP_MOVE_COUNT_CHANGED, groupId);
        }
        if (!assignments.isEmpty()) {
            log.info("[그룹삭제] 종목을 분류에서 뺌 | groupId={}|count={}", groupId, assignments.size());
            mineStockGroupRepository.deleteAll(assignments);
            // 배정 행을 먼저 지워야, 이 업종을 가리키는 FK 때문에 삭제가 실패하지 않는다.
            mineStockGroupRepository.flush();
        }
        mineGroupRepository.delete(target);
        // 지운 업종·배정은 시각을 남기지 못하므로 "마지막 수정 시각"을 따로 올린다.
        mineGroupRepository.markEdited(userId, market);
    }

    private List<String> findSubGroupNames(Long groupId, Map<Long, List<MineGroup>> groupByParentId) {
        return groupByParentId.getOrDefault(groupId, List.of()).stream()
                .map(MineGroup::getName)
                .toList();
    }

    /** 보호 업종(신규 상장·거래 정지·미분류)은 삭제·이름 변경·이동을 하지 못하고, 그 아래에 하위 업종을 만들 수도 없다. */
    private void requireNotProtected(MineGroup group) {
        if (group.isProtected()) {
            throw new ConflictException(
                    group.getMarket() == ClassificationMarket.KOREA
                            ? ErrorCode.GROUP_PROTECTED
                            : ErrorCode.GROUP_PROTECTED_UNCLASSIFIED,
                    group.getId());
        }
    }

    /** 보호 업종 이름은 다른 업종이 쓸 수 없다. 보호 업종 자체는 서버가 ProtectedGroupService로 만든다. */
    private void requireNotReservedName(ClassificationMarket market, String name) {
        if (market.isReservedName(name)) {
            throw new ConflictException(ErrorCode.GROUP_NAME_RESERVED, name);
        }
    }

    /** 그룹 전체 스냅샷을 id 조회용/parentId 그룹핑용 두 가지 형태로 함께 준비해둔다.
     * reparent/deletePreview/delete처럼 둘 다 필요한 경우에만 사용. */
    private record GroupMaps(Map<Long, MineGroup> groupById, Map<Long, List<MineGroup>> groupByParentId) {}

    private GroupMaps getGroupMaps(ClassificationMarket market) {
        List<MineGroup> groups = findAllGroups(CurrentUser.requireId(), market);
        Map<Long, MineGroup> groupById = new HashMap<>();
        Map<Long, List<MineGroup>> groupByParentId = new HashMap<>();
        for (MineGroup group : groups) {
            groupById.put(group.getId(), group);
            groupByParentId
                    .computeIfAbsent(group.getParentId(), key -> new ArrayList<>())
                    .add(group);
        }
        return new GroupMaps(groupById, groupByParentId);
    }

    private List<MineGroup> findAllGroups(Long userId, ClassificationMarket market) {
        return mineGroupRepository.findAllByUserIdAndMarket(userId, market);
    }

    private MineGroup findOwnedGroup(ClassificationMarket market, Long groupId, Long userId) {
        return mineGroupRepository
                .findByIdAndUserIdAndMarket(groupId, userId, market)
                .orElseThrow(() -> new NotFoundException(ErrorCode.GROUP_NOT_FOUND, groupId));
    }

    private MineGroup findGroup(Long groupId, Map<Long, MineGroup> groupById) {
        MineGroup group = groupById.get(groupId);
        if (group == null) {
            throw new NotFoundException(ErrorCode.GROUP_NOT_FOUND, groupId);
        }
        return group;
    }

    private List<Long> collectSubGroupIds(Long groupId, Map<Long, List<MineGroup>> groupByParentId) {
        List<Long> collectedIds = new ArrayList<>();
        collectedIds.add(groupId);
        collectSubGroups(groupId, groupByParentId, collectedIds);
        return collectedIds;
    }

    private void collectSubGroups(Long parentId, Map<Long, List<MineGroup>> groupByParentId, List<Long> collectedIds) {
        for (MineGroup child : groupByParentId.getOrDefault(parentId, List.of())) {
            collectedIds.add(child.getId());
            collectSubGroups(child.getId(), groupByParentId, collectedIds);
        }
    }

    private GroupItem toItem(MineGroup group) {
        return new GroupItem(group.getId(), group.getName(), group.getParentId(), group.getDepth(), group.isExcluded());
    }
}
