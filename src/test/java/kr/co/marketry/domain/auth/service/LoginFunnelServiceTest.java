package kr.co.marketry.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.auth.dto.AdminLoginFunnelResponse;
import kr.co.marketry.domain.auth.dto.LoginEventRequest;
import kr.co.marketry.domain.auth.repository.LoginFunnelRepository;
import kr.co.marketry.domain.auth.repository.LoginFunnelRepository.Row;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.server.ResponseStatusException;

class LoginFunnelServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);
    private final LoginFunnelRepository repository = mock(LoginFunnelRepository.class);
    private final LoginFunnelService service = new LoginFunnelService(repository);

    @Test
    void 창_열림은_제공자_없이_센다() {
        service.record(TODAY, new LoginEventRequest("OPEN", null));

        verify(repository).record(TODAY, "OPEN", "");
    }

    @Test
    void 시작과_결과는_제공자별로_센다() {
        service.record(TODAY, new LoginEventRequest("START", "kakao"));
        service.record(TODAY, new LoginEventRequest("CANCEL", "kakao"));

        verify(repository).record(TODAY, "START", "kakao");
        verify(repository).record(TODAY, "CANCEL", "kakao");
    }

    @ParameterizedTest
    @CsvSource(
            value = {"OPEN,google", "START,NULL", "START,apple", "LOGIN,google", "NULL,NULL"},
            nullValues = "NULL")
    void 정해진_값이_아니면_거절한다(String step, String provider) {
        assertThatThrownBy(() -> service.record(TODAY, new LoginEventRequest(step, provider)))
                .isInstanceOf(ResponseStatusException.class);
        verify(repository, never()).record(any(), anyString(), anyString());
    }

    @Test
    void 단계별_합과_제공자별_합을_돌려준다() {
        when(repository.sumByStepAndProvider(TODAY.minusDays(6), TODAY))
                .thenReturn(List.of(
                        new Row("OPEN", "", 10),
                        new Row("START", "google", 4),
                        new Row("START", "naver", 2),
                        new Row("SUCCESS", "naver", 1),
                        new Row("CANCEL", "google", 3)));

        AdminLoginFunnelResponse result = service.summarize(TODAY, 7);

        assertThat(result.opens()).isEqualTo(10);
        assertThat(result.starts()).isEqualTo(6);
        assertThat(result.successes()).isEqualTo(1);
        assertThat(result.cancels()).isEqualTo(3);
        assertThat(result.failures()).isZero();
        assertThat(result.byProvider())
                .containsExactly(
                        new AdminLoginFunnelResponse.Provider("google", 4, 0, 3, 0),
                        new AdminLoginFunnelResponse.Provider("naver", 2, 1, 0, 0),
                        new AdminLoginFunnelResponse.Provider("kakao", 0, 0, 0, 0));
    }
}
