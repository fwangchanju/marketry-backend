package kr.co.marketry.domain.banner.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import kr.co.marketry.domain.banner.service.BannerCampaignService;
import kr.co.marketry.domain.banner.service.BannerCampaignService.ImagePayload;
import org.junit.jupiter.api.Test;

class PublicBannerControllerTest {
    private final BannerCampaignService service = mock(BannerCampaignService.class);
    private final PublicBannerController controller = new PublicBannerController(service);

    @Test
    void 판_번호가_있는_그림은_30일_보관한다() {
        assertThat(cacheControlOf(1798460436364L)).contains("max-age=2592000");
    }

    @Test
    void 판_번호가_없는_그림은_1분만_보관한다() {
        assertThat(cacheControlOf(null)).contains("max-age=60");
    }

    private String cacheControlOf(Long version) {
        when(service.publicImage(2L)).thenReturn(new ImagePayload(new byte[] {1}, "image/png"));
        return controller.image(2L, version).getHeaders().getCacheControl();
    }
}
