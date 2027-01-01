package kr.co.marketry.domain.auth.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.co.marketry.domain.auth.dto.ClientMetricEventRequest;
import kr.co.marketry.domain.auth.repository.AdminDashboardMetricRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ClientMetricControllerTest {

    private final AdminDashboardMetricRepository repository = mock(AdminDashboardMetricRepository.class);
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ClientMetricController(repository))
            .build();

    private static MockHttpServletRequestBuilder mapOpened() {
        return post("/api/metrics/client-events")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"page\":\"MAP\",\"type\":\"PAGE_LOAD\",\"durationMs\":20}");
    }

    @Test
    void 사람이_연_화면은_센다() throws Exception {
        mockMvc.perform(mapOpened().header("User-Agent", "Mozilla/5.0 (Macintosh) Safari/605.1.15"))
                .andExpect(status().isNoContent());

        verify(repository).record(any(), eq(new ClientMetricEventRequest("MAP", "PAGE_LOAD", 20L)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)",
                "Mozilla/5.0 (compatible; Yeti/1.1; +https://naver.me/spd)",
                "Mozilla/5.0 HeadlessChrome/131.0",
                " "
            })
    void 로봇이_연_화면은_세지_않는다(String userAgent) throws Exception {
        mockMvc.perform(mapOpened().header("User-Agent", userAgent)).andExpect(status().isNoContent());

        verify(repository, never()).record(any(), any());
    }

    @Test
    void 브라우저_정보가_없으면_세지_않는다() throws Exception {
        mockMvc.perform(mapOpened()).andExpect(status().isNoContent());

        verify(repository, never()).record(any(), any());
    }

    @Test
    void 텔레그램_캡처_시간은_자동_브라우저여도_센다() throws Exception {
        mockMvc.perform(post("/api/metrics/client-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"page\":\"MAP\",\"type\":\"MAP_MOBILE_CAPTURE\",\"durationMs\":900}")
                        .header("User-Agent", "Mozilla/5.0 HeadlessChrome/131.0"))
                .andExpect(status().isNoContent());

        verify(repository).record(any(), eq(new ClientMetricEventRequest("MAP", "MAP_MOBILE_CAPTURE", 900L)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SUMMARY", "HOME"})
    void 옛_화면이_보낸_HOME도_SUMMARY로_센다(String page) throws Exception {
        mockMvc.perform(post("/api/metrics/client-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"page\":\"" + page + "\",\"type\":\"PAGE_LOAD\",\"durationMs\":20}")
                        .header("User-Agent", "Mozilla/5.0 (Macintosh) Safari/605.1.15"))
                .andExpect(status().isNoContent());

        verify(repository).record(any(), eq(new ClientMetricEventRequest("SUMMARY", "PAGE_LOAD", 20L)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"GROUP", "SECTOR"})
    void 옛_화면이_보낸_SECTOR도_GROUP으로_센다(String page) throws Exception {
        mockMvc.perform(post("/api/metrics/client-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"page\":\"" + page + "\",\"type\":\"PAGE_LOAD\",\"durationMs\":20}")
                        .header("User-Agent", "Mozilla/5.0 (Macintosh) Safari/605.1.15"))
                .andExpect(status().isNoContent());

        verify(repository).record(any(), eq(new ClientMetricEventRequest("GROUP", "PAGE_LOAD", 20L)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"COMPARE", "CALENDAR", "TREND"})
    void 새로_더한_화면도_센다(String page) throws Exception {
        mockMvc.perform(post("/api/metrics/client-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"page\":\"" + page + "\",\"type\":\"PAGE_LOAD\",\"durationMs\":20}")
                        .header("User-Agent", "Mozilla/5.0 (Macintosh) Safari/605.1.15"))
                .andExpect(status().isNoContent());

        verify(repository).record(any(), eq(new ClientMetricEventRequest(page, "PAGE_LOAD", 20L)));
    }

    @Test
    void 없는_화면_이름은_받지_않는다() throws Exception {
        mockMvc.perform(post("/api/metrics/client-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"page\":\"CUSTOM\",\"type\":\"PAGE_LOAD\",\"durationMs\":20}")
                        .header("User-Agent", "Mozilla/5.0 (Macintosh) Safari/605.1.15"))
                .andExpect(status().isBadRequest());

        verify(repository, never()).record(any(), any());
    }
}
