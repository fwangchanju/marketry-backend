package kr.co.marketry.domain.auth.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.co.marketry.domain.auth.dto.LoginEventRequest;
import kr.co.marketry.domain.auth.service.LoginFunnelService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class LoginEventControllerTest {
    private final LoginFunnelService service = mock(LoginFunnelService.class);
    private final MockMvc mockMvc =
            MockMvcBuilders.standaloneSetup(new LoginEventController(service)).build();

    private static MockHttpServletRequestBuilder started() {
        return post("/api/metrics/login-events")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"step\":\"START\",\"provider\":\"google\"}");
    }

    @Test
    void 사람이_보낸_로그인_단계는_센다() throws Exception {
        mockMvc.perform(started().header("User-Agent", "Mozilla/5.0 (Macintosh) Safari/605.1.15"))
                .andExpect(status().isNoContent());

        verify(service).record(any(), eq(new LoginEventRequest("START", "google")));
    }

    @Test
    void 로봇이_보낸_로그인_단계는_세지_않는다() throws Exception {
        mockMvc.perform(started().header("User-Agent", "Mozilla/5.0 HeadlessChrome/131.0"))
                .andExpect(status().isNoContent());

        verify(service, never()).record(any(), any());
    }
}
