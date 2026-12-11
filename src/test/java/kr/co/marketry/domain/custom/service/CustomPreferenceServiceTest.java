package kr.co.marketry.domain.custom.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.custom.dto.PreferenceChangeRequest;
import kr.co.marketry.domain.custom.entity.UserPreference;
import kr.co.marketry.domain.custom.repository.UserPreferenceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class CustomPreferenceServiceTest {

    private static final long USER_ID = 7L;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final UserPreferenceRepository repository = mock(UserPreferenceRepository.class);
    private final CustomPreferenceService service = new CustomPreferenceService(repository, objectMapper);
    private MockedStatic<CurrentUser> currentUser;

    @BeforeEach
    void setUp() {
        currentUser = mockStatic(CurrentUser.class);
        currentUser.when(CurrentUser::requireId).thenReturn(USER_ID);
    }

    @AfterEach
    void tearDown() {
        currentUser.close();
    }

    @Test
    void 보낸_항목만_바꾸고_나머지는_남긴다() throws Exception {
        UserPreference preference = stored("{\"kept\":1,\"changed\":2,\"removed\":3}");
        Map<String, Object> values = new HashMap<>();
        values.put("changed", 9);
        values.put("noLimit", null);

        service.changePreferences(new PreferenceChangeRequest(values, List.of("removed")));

        Map<?, ?> saved = objectMapper.readValue(preference.getPayload(), Map.class);
        assertThat(saved).hasSize(3);
        assertThat(saved.get("kept")).isEqualTo(1);
        assertThat(saved.get("changed")).isEqualTo(9);
        assertThat(saved.containsKey("noLimit")).isTrue();
        verify(repository).save(preference);
    }

    @Test
    void 값이나_지울_이름을_보내지_않아도_된다() {
        UserPreference preference = stored("{\"kept\":1}");

        service.changePreferences(new PreferenceChangeRequest(null, null));

        assertThat(preference.getPayload()).isEqualTo("{\"kept\":1}");
    }

    @Test
    void 너무_큰_설정은_저장하지_않는다() {
        stored("{}");
        PreferenceChangeRequest request = new PreferenceChangeRequest(Map.of("big", "x".repeat(100_001)), List.of());

        assertThatThrownBy(() -> service.changePreferences(request)).isInstanceOf(BadRequestException.class);
        verify(repository, never()).save(any());
    }

    private UserPreference stored(String payload) {
        UserPreference preference = UserPreference.createEmpty(USER_ID);
        preference.overwrite(payload);
        when(repository.findWithLockByUserId(USER_ID)).thenReturn(Optional.of(preference));
        return preference;
    }
}
