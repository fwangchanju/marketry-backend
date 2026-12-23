package kr.co.marketry.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import kr.co.marketry.domain.auth.entity.UserAccount;
import kr.co.marketry.domain.auth.enums.Role;
import kr.co.marketry.domain.auth.repository.UserAccessDailyRepository;
import kr.co.marketry.domain.auth.repository.UserAccountRepository;
import kr.co.marketry.domain.auth.repository.UserProfileRepository;
import kr.co.marketry.domain.auth.repository.UserRefreshTokenRepository;
import kr.co.marketry.domain.mine.repository.MineSectorRepository;
import kr.co.marketry.domain.mine.repository.MineSnapshotRepository;
import kr.co.marketry.domain.mine.repository.MineStockAliasRepository;
import kr.co.marketry.domain.mine.repository.MineStockSectorRepository;
import kr.co.marketry.domain.setting.repository.ColorScaleThresholdRepository;
import kr.co.marketry.domain.setting.repository.MarketValueTierThresholdRepository;
import kr.co.marketry.domain.setting.repository.UserPreferenceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class AccountWithdrawalServiceTest {
    private static final long USER_ID = 42L;

    private final UserAccountRepository userAccountRepository = mock(UserAccountRepository.class);
    private final UserProfileRepository userProfileRepository = mock(UserProfileRepository.class);
    private final UserRefreshTokenRepository userRefreshTokenRepository = mock(UserRefreshTokenRepository.class);
    private final UserAccessDailyRepository userAccessDailyRepository = mock(UserAccessDailyRepository.class);
    private final UserPreferenceRepository userPreferenceRepository = mock(UserPreferenceRepository.class);
    private final MineStockSectorRepository mineStockSectorRepository = mock(MineStockSectorRepository.class);
    private final MineStockAliasRepository mineStockAliasRepository = mock(MineStockAliasRepository.class);
    private final MineSectorRepository mineSectorRepository = mock(MineSectorRepository.class);
    private final MineSnapshotRepository mineSnapshotRepository = mock(MineSnapshotRepository.class);
    private final ColorScaleThresholdRepository colorScaleThresholdRepository =
            mock(ColorScaleThresholdRepository.class);
    private final MarketValueTierThresholdRepository marketValueTierThresholdRepository =
            mock(MarketValueTierThresholdRepository.class);
    private final AccountWithdrawalService service = new AccountWithdrawalService(
            userAccountRepository,
            userProfileRepository,
            userAccessDailyRepository,
            userRefreshTokenRepository,
            userPreferenceRepository,
            mineStockSectorRepository,
            mineStockAliasRepository,
            mineSectorRepository,
            mineSnapshotRepository,
            colorScaleThresholdRepository,
            marketValueTierThresholdRepository);

    @Test
    void 탈퇴하면_종목_배정_업종_스냅샷_순서로_지우고_회원을_마지막에_지운다() {
        UserAccount user = user(Role.USER, "https://accounts.google.com");
        when(userAccountRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        service.withdraw(USER_ID);

        var order = inOrder(
                mineStockSectorRepository,
                mineSectorRepository,
                mineSnapshotRepository,
                userProfileRepository,
                userAccountRepository);
        order.verify(mineStockSectorRepository).deleteAllOfWithdrawnUser(USER_ID);
        order.verify(mineSectorRepository).deleteAllOfWithdrawnUser(USER_ID);
        order.verify(mineSnapshotRepository).deleteAllOfWithdrawnUser(USER_ID);
        order.verify(userProfileRepository).deleteAllOfUser(USER_ID);
        order.verify(userAccountRepository).deleteById(USER_ID);
        verify(mineStockAliasRepository).deleteAllOfUser(USER_ID);
        verify(colorScaleThresholdRepository).deleteAllOfUser(USER_ID);
        verify(marketValueTierThresholdRepository).deleteAllByUserId(USER_ID);
        verify(userPreferenceRepository).deleteAllOfUser(USER_ID);
        verify(userRefreshTokenRepository).deleteAllOfUser(USER_ID);
        verify(userAccessDailyRepository).deleteAllOfUser(USER_ID);
    }

    @Test
    void 관리자는_탈퇴할_수_없고_아무것도_지우지_않는다() {
        UserAccount user = user(Role.ADMIN, "https://accounts.google.com");
        when(userAccountRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.withdraw(USER_ID))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(userAccountRepository, never()).deleteById(any());
        verify(mineSectorRepository, never()).deleteAllOfWithdrawnUser(any());
    }

    @Test
    void 시스템_회원은_탈퇴할_수_없다() {
        UserAccount user = user(Role.USER, UserAccount.SYSTEM_ISSUER);
        when(userAccountRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.withdraw(USER_ID)).isInstanceOf(ResponseStatusException.class);
        verify(userAccountRepository, never()).deleteById(any());
    }

    @Test
    void 없는_회원이면_404를_던진다() {
        when(userAccountRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.withdraw(USER_ID))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private UserAccount user(Role role, String issuer) {
        UserAccount user = mock(UserAccount.class);
        when(user.getRole()).thenReturn(role);
        when(user.getIssuer()).thenReturn(issuer);
        return user;
    }
}
