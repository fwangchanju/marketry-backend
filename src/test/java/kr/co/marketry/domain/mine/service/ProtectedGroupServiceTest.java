package kr.co.marketry.domain.mine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.enums.ProtectedGroup;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ProtectedGroupServiceTest {

    private static final long USER_ID = 41L;

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final ProtectedGroupService service = new ProtectedGroupService(jdbcTemplate);

    @Test
    void ensureForUser_보호_업종_세_개를_각각_없을_때만_추가한다() {
        service.ensureForUser(USER_ID, ClassificationMarket.KOREA);

        for (ProtectedGroup kind :
                List.of(ProtectedGroup.UNCLASSIFIED, ProtectedGroup.NEW_LISTING, ProtectedGroup.SUSPENDED)) {
            verify(jdbcTemplate).update(anyString(), eq(USER_ID), eq("KOREA"), eq(kind.getGroupName()));
        }
        verify(jdbcTemplate, times(3)).update(anyString(), eq(USER_ID), anyString(), anyString());
    }

    @Test
    void ensureForAllUsers_추가된_행_수를_합해서_돌려준다() {
        when(jdbcTemplate.update(anyString(), eq("신규 상장"))).thenReturn(2);
        when(jdbcTemplate.update(anyString(), eq("거래 정지"))).thenReturn(0);
        when(jdbcTemplate.update(anyString(), eq("미분류"))).thenReturn(1);

        assertThat(service.ensureForAllUsers()).isEqualTo(3);
        verify(jdbcTemplate, times(3)).update(anyString(), anyString());
    }

    @Test
    void 보호_업종_이름은_띄어쓰기까지_정해진_값이다() {
        assertThat(ClassificationMarket.KOREA.protectedGroupNames()).containsExactly("미분류", "신규 상장", "거래 정지");
        assertThat(ClassificationMarket.KOREA.isReservedName("거래정지")).isFalse();
        assertThat(ClassificationMarket.KOREA.isReservedName("거래 정지")).isTrue();
    }

    @Test
    void ensureForUser_일본과_미국에는_미분류와_신규_편입만_추가한다() {
        service.ensureForUser(USER_ID, ClassificationMarket.JAPAN);

        verify(jdbcTemplate).update(anyString(), eq(USER_ID), eq("JAPAN"), eq("미분류"));
        verify(jdbcTemplate).update(anyString(), eq(USER_ID), eq("JAPAN"), eq("신규 편입"));
        verify(jdbcTemplate, times(2)).update(anyString(), eq(USER_ID), anyString(), anyString());
        assertThat(ClassificationMarket.KOREA.isProtectedName("신규 편입")).isFalse();
        assertThat(ClassificationMarket.TAIWAN.protectedGroupNames()).containsExactly("미분류", "신규 상장");
        assertThat(ClassificationMarket.USA.isProtectedName("거래 정지")).isFalse();
        assertThat(ClassificationMarket.USA.isReservedName("거래 정지")).isTrue();
    }
}
