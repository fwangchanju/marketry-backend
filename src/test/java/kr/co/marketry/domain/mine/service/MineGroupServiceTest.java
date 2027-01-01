package kr.co.marketry.domain.mine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kr.co.marketry.common.exception.ConflictException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.auth.enums.Role;
import kr.co.marketry.domain.auth.service.AuthenticatedUserPrincipal;
import kr.co.marketry.domain.mine.entity.MineGroup;
import kr.co.marketry.domain.mine.entity.MineStockGroup;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.GroupDeleteBlockReason;
import kr.co.marketry.domain.mine.enums.ProtectedGroup;
import kr.co.marketry.domain.mine.repository.MineGroupRepository;
import kr.co.marketry.domain.mine.repository.MineStockGroupRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

class MineGroupServiceTest {

    private static final long USER_ID = 41L;

    private final MineGroupRepository groupRepository = Mockito.mock(MineGroupRepository.class);
    private final MineStockGroupRepository stockGroupRepository = Mockito.mock(MineStockGroupRepository.class);
    private final ProtectedGroupService protectedGroupService = Mockito.mock(ProtectedGroupService.class);
    private final SuspendedStockClassificationService suspendedClassification =
            Mockito.mock(SuspendedStockClassificationService.class);
    private final MineGroupService service =
            new MineGroupService(groupRepository, stockGroupRepository, protectedGroupService, suspendedClassification);

    @BeforeEach
    void authenticateUser() {
        var principal = new AuthenticatedUserPrincipal(USER_ID, Role.USER);
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createParent_저장할_그룹에_현재_사용자_id를_설정한다() {
        when(groupRepository.existsByUserIdAndMarketAndName(USER_ID, ClassificationMarket.KOREA, "반도체"))
                .thenReturn(false);
        when(groupRepository.save(any(MineGroup.class))).thenAnswer(invocation -> {
            MineGroup group = invocation.getArgument(0);
            ReflectionTestUtils.setField(group, "id", 12L);
            return group;
        });

        var created = service.createParent(ClassificationMarket.KOREA, "반도체");

        assertThat(created.id()).isEqualTo(12L);
        assertThat(created.name()).isEqualTo("반도체");
        verify(groupRepository).existsByUserIdAndMarketAndName(USER_ID, ClassificationMarket.KOREA, "반도체");
        verify(groupRepository).save(Mockito.argThat(group -> group.getUserId().equals(USER_ID)));
    }

    @Test
    void reparent_다른_사용자의_그룹을_찾지_않는다() {
        MineGroup ownGroup = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "내 그룹");
        ReflectionTestUtils.setField(ownGroup, "id", 10L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(ownGroup));

        assertThatThrownBy(() -> service.reparent(ClassificationMarket.KOREA, 99L, null))
                .isInstanceOf(NotFoundException.class);

        verify(groupRepository).findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA);
    }

    @Test
    void rename_다른_사용자가_소유한_id를_사용하지_않는다() {
        when(groupRepository.findByIdAndUserIdAndMarket(99L, USER_ID, ClassificationMarket.KOREA))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.rename(ClassificationMarket.KOREA, 99L, "이름 변경"))
                .isInstanceOf(NotFoundException.class);

        verify(groupRepository).findByIdAndUserIdAndMarket(99L, USER_ID, ClassificationMarket.KOREA);
    }

    @Test
    void delete_신규_상장_최상위_업종은_삭제할_수_없다() {
        MineGroup listing = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, MineGroup.NEW_LISTING_NAME);
        ReflectionTestUtils.setField(listing, "id", 10L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(listing));

        assertThatThrownBy(() -> service.delete(ClassificationMarket.KOREA, 10L, 0))
                .isInstanceOf(ConflictException.class);

        verify(groupRepository, Mockito.never()).delete(any());
    }

    @Test
    void deletePreview_신규_상장_최상위_업종은_삭제할_수_없는_것으로_알린다() {
        MineGroup listing = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, MineGroup.NEW_LISTING_NAME);
        ReflectionTestUtils.setField(listing, "id", 10L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(listing));

        var preview = service.deletePreview(ClassificationMarket.KOREA, 10L);

        assertThat(preview.deletable()).isFalse();
        assertThat(preview.groupName()).isEqualTo("신규 상장");
    }

    private MineGroup protectedGroup(ProtectedGroup kind, long id) {
        MineGroup group = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, kind.getGroupName());
        ReflectionTestUtils.setField(group, "id", id);
        return group;
    }

    @Test
    void delete_한국_보호_업종_세_가지는_모두_삭제할_수_없다() {
        for (ProtectedGroup kind :
                List.of(ProtectedGroup.UNCLASSIFIED, ProtectedGroup.NEW_LISTING, ProtectedGroup.SUSPENDED)) {
            MineGroup protectedOne = protectedGroup(kind, 10L);
            when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                    .thenReturn(List.of(protectedOne));

            assertThatThrownBy(() -> service.delete(ClassificationMarket.KOREA, 10L, 0))
                    .isInstanceOf(ConflictException.class);
            assertThat(service.deletePreview(ClassificationMarket.KOREA, 10L).deletable())
                    .isFalse();
        }
        verify(groupRepository, Mockito.never()).delete(any());
    }

    @Test
    void rename_보호_업종은_이름을_바꿀_수_없다() {
        MineGroup unclassified = protectedGroup(ProtectedGroup.UNCLASSIFIED, 10L);
        when(groupRepository.findByIdAndUserIdAndMarket(10L, USER_ID, ClassificationMarket.KOREA))
                .thenReturn(Optional.of(unclassified));

        assertThatThrownBy(() -> service.rename(ClassificationMarket.KOREA, 10L, "기타"))
                .isInstanceOf(ConflictException.class);

        assertThat(unclassified.getName()).isEqualTo("미분류");
    }

    @Test
    void rename_다른_업종은_보호_업종_이름으로_바꿀_수_없다() {
        MineGroup own = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "내 업종");
        ReflectionTestUtils.setField(own, "id", 11L);
        when(groupRepository.findByIdAndUserIdAndMarket(11L, USER_ID, ClassificationMarket.KOREA))
                .thenReturn(Optional.of(own));

        assertThatThrownBy(() -> service.rename(ClassificationMarket.KOREA, 11L, "거래 정지"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining(ErrorCode.GROUP_NAME_RESERVED.getMessage());

        assertThat(own.getName()).isEqualTo("내 업종");
    }

    @Test
    void createParent_보호_업종_이름으로는_만들_수_없다() {
        assertThatThrownBy(() -> service.createParent(ClassificationMarket.KOREA, "신규 상장"))
                .isInstanceOf(ConflictException.class);

        verify(groupRepository, Mockito.never()).save(any());
    }

    @Test
    void createChild_보호_업종_이름으로는_만들_수_없고_보호_업종_아래에도_만들_수_없다() {
        MineGroup parent = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "헬스케어");
        ReflectionTestUtils.setField(parent, "id", 20L);
        MineGroup unclassified = protectedGroup(ProtectedGroup.UNCLASSIFIED, 10L);
        when(groupRepository.findByIdAndUserIdAndMarket(20L, USER_ID, ClassificationMarket.KOREA))
                .thenReturn(Optional.of(parent));
        when(groupRepository.findByIdAndUserIdAndMarket(10L, USER_ID, ClassificationMarket.KOREA))
                .thenReturn(Optional.of(unclassified));

        assertThatThrownBy(() -> service.createChild(ClassificationMarket.KOREA, "미분류", 20L))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.createChild(ClassificationMarket.KOREA, "하위", 10L))
                .isInstanceOf(ConflictException.class);

        verify(groupRepository, Mockito.never()).save(any());
    }

    @Test
    void reparent_보호_업종은_옮길_수_없고_보호_업종_아래로도_옮길_수_없다() {
        MineGroup suspended = protectedGroup(ProtectedGroup.SUSPENDED, 10L);
        MineGroup own = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "내 업종");
        ReflectionTestUtils.setField(own, "id", 11L);
        MineGroup target = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "다른 업종");
        ReflectionTestUtils.setField(target, "id", 12L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(suspended, own, target));

        assertThatThrownBy(() -> service.reparent(ClassificationMarket.KOREA, 10L, 12L))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.reparent(ClassificationMarket.KOREA, 10L, null))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.reparent(ClassificationMarket.KOREA, 11L, 10L))
                .isInstanceOf(ConflictException.class);

        assertThat(own.getParentId()).isNull();
        assertThat(suspended.getParentId()).isNull();
    }

    @Test
    void 하위_업종에_있는_같은_이름은_보호_업종이_아니다() {
        MineGroup parent = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "기타");
        ReflectionTestUtils.setField(parent, "id", 30L);
        MineGroup nested = MineGroup.createChild(USER_ID, "미분류", parent);

        assertThat(nested.isProtected()).isFalse();
        assertThat(protectedGroup(ProtectedGroup.UNCLASSIFIED, 31L).isProtected())
                .isTrue();
    }

    @Test
    void reset_초기화한_뒤_보호_업종을_다시_채운다() {
        service.reset(ClassificationMarket.KOREA);

        verify(protectedGroupService).ensureForUser(USER_ID, ClassificationMarket.KOREA);
        verify(suspendedClassification).applyCurrentExclusionsToUser(USER_ID);
    }

    private MineGroup groupWithId(MineGroup group, long id) {
        ReflectionTestUtils.setField(group, "id", id);
        return group;
    }

    @Test
    void deletePreview_하위_업종이_있으면_삭제할_수_없고_하위_업종_이름을_알린다() {
        MineGroup parent = groupWithId(MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "헬스케어"), 20L);
        MineGroup child = groupWithId(MineGroup.createChild(USER_ID, "CxO", parent), 21L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(parent, child));

        var preview = service.deletePreview(ClassificationMarket.KOREA, 20L);

        assertThat(preview.deletable()).isFalse();
        assertThat(preview.blockReason()).isEqualTo(GroupDeleteBlockReason.HAS_SUB_GROUPS);
        assertThat(preview.subGroupNames()).containsExactly("CxO");
        assertThatThrownBy(() -> service.delete(ClassificationMarket.KOREA, 20L, 0))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining(ErrorCode.GROUP_HAS_SUB_GROUPS.getMessage());
        verify(groupRepository, Mockito.never()).delete(any());
    }

    @Test
    void deletePreview_종목이_담겨_있어도_삭제할_수_있고_옮길_종목_수를_알린다() {
        MineGroup cro = groupWithId(MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "CRO"), 30L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(cro));
        when(stockGroupRepository.findByIdUserIdAndGroupId(USER_ID, 30L))
                .thenReturn(List.of(
                        MineStockGroup.create(USER_ID, ClassificationMarket.KOREA, "199730", 30L),
                        MineStockGroup.create(USER_ID, ClassificationMarket.KOREA, "223250", 30L)));

        var preview = service.deletePreview(ClassificationMarket.KOREA, 30L);

        assertThat(preview.deletable()).isTrue();
        assertThat(preview.moveStockCount()).isEqualTo(2);
        assertThat(preview.blockReason()).isNull();
    }

    @Test
    void delete_담긴_종목_전부를_분류에서_빼고_업종을_지운다() {
        MineGroup cro = groupWithId(MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "CRO"), 30L);
        MineGroup unclassified = protectedGroup(ProtectedGroup.UNCLASSIFIED, 40L);
        MineStockGroup first = MineStockGroup.create(USER_ID, ClassificationMarket.KOREA, "199730", 30L);
        MineStockGroup second = MineStockGroup.create(USER_ID, ClassificationMarket.KOREA, "223250", 30L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(cro, unclassified));
        when(stockGroupRepository.findLockedByIdUserIdAndGroupId(USER_ID, 30L)).thenReturn(List.of(first, second));

        service.delete(ClassificationMarket.KOREA, 30L, 2);

        // 미분류로 옮기지 않는다.
        assertThat(first.getGroupId()).isEqualTo(30L);
        var order = Mockito.inOrder(stockGroupRepository, groupRepository);
        order.verify(stockGroupRepository).deleteAll(List.of(first, second));
        order.verify(stockGroupRepository).flush();
        order.verify(groupRepository).delete(cro);
        // 지운 배정은 시각을 남기지 못하므로 마지막 수정 시각을 따로 올린다.
        order.verify(groupRepository).markEdited(USER_ID, ClassificationMarket.KOREA);
    }

    @Test
    void delete_미리보기에서_확인한_종목_수와_다르면_삭제하지_않는다() {
        MineGroup cro = groupWithId(MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "CRO"), 30L);
        MineStockGroup only = MineStockGroup.create(USER_ID, ClassificationMarket.KOREA, "199730", 30L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(cro));
        when(stockGroupRepository.findLockedByIdUserIdAndGroupId(USER_ID, 30L)).thenReturn(List.of(only));

        assertThatThrownBy(() -> service.delete(ClassificationMarket.KOREA, 30L, 5))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining(ErrorCode.GROUP_MOVE_COUNT_CHANGED.getMessage());

        assertThat(only.getGroupId()).isEqualTo(30L);
        verify(groupRepository, Mockito.never()).delete(any());
    }

    @Test
    void delete_종목이_없으면_바로_지운다() {
        MineGroup empty = groupWithId(MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "빈 업종"), 31L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(empty));
        when(stockGroupRepository.findLockedByIdUserIdAndGroupId(USER_ID, 31L)).thenReturn(List.of());

        service.delete(ClassificationMarket.KOREA, 31L, 0);

        verify(groupRepository).delete(empty);
        verify(groupRepository).markEdited(USER_ID, ClassificationMarket.KOREA);
        verify(stockGroupRepository, Mockito.never()).deleteAll(any());
    }

    @Test
    void delete_업종_행과_배정_행을_잠근_뒤_종목_수를_비교한다() {
        MineGroup empty = groupWithId(MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "빈 업종"), 31L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(empty));
        when(stockGroupRepository.findLockedByIdUserIdAndGroupId(USER_ID, 31L)).thenReturn(List.of());

        service.delete(ClassificationMarket.KOREA, 31L, 0);

        var order = Mockito.inOrder(groupRepository, stockGroupRepository);
        order.verify(groupRepository).findLockedByIdAndUserIdAndMarket(31L, USER_ID, ClassificationMarket.KOREA);
        order.verify(stockGroupRepository).findLockedByIdUserIdAndGroupId(USER_ID, 31L);
    }

    @Test
    void createChild_소분류_아래에는_만들_수_없다() {
        MineGroup major = MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "대");
        MineGroup middle = MineGroup.createChild(USER_ID, "중", major);
        MineGroup minor = MineGroup.createChild(USER_ID, "소", middle);
        ReflectionTestUtils.setField(minor, "id", 12L);
        when(groupRepository.findByIdAndUserIdAndMarket(12L, USER_ID, ClassificationMarket.KOREA))
                .thenReturn(Optional.of(minor));

        assertThatThrownBy(() -> service.createChild(ClassificationMarket.KOREA, "더 아래", 12L))
                .isInstanceOf(ConflictException.class);

        verify(groupRepository, Mockito.never()).save(any());
    }

    @Test
    void reparent_하위_그룹까지_3단계를_넘으면_옮기지_않는다() {
        MineGroup target = groupWithId(MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "옮길 그룹"), 10L);
        MineGroup child = groupWithId(MineGroup.createChild(USER_ID, "하위", target), 11L);
        MineGroup major = groupWithId(MineGroup.createParent(USER_ID, ClassificationMarket.KOREA, "대"), 20L);
        MineGroup middle = groupWithId(MineGroup.createChild(USER_ID, "중", major), 21L);
        when(groupRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(target, child, major, middle));

        assertThatThrownBy(() -> service.reparent(ClassificationMarket.KOREA, 10L, 21L))
                .isInstanceOf(ConflictException.class);
        assertThat(target.getParentId()).isNull();
        assertThat(child.getDepth()).isEqualTo(1);

        service.reparent(ClassificationMarket.KOREA, 10L, 20L);
        assertThat(target.getParentId()).isEqualTo(20L);
        assertThat(child.getDepth()).isEqualTo(2);
    }
}
