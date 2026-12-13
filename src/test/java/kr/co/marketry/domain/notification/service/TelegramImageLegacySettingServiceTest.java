package kr.co.marketry.domain.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.marketry.domain.custom.dto.CustomValueTierItem;
import kr.co.marketry.domain.custom.entity.CustomSector;
import kr.co.marketry.domain.custom.entity.DefaultPreference;
import kr.co.marketry.domain.custom.entity.UserPreference;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import kr.co.marketry.domain.custom.repository.CustomSectorRepository;
import kr.co.marketry.domain.custom.repository.DefaultPreferenceRepository;
import kr.co.marketry.domain.custom.repository.UserPreferenceRepository;
import kr.co.marketry.domain.custom.service.CustomValueTierThresholdService;
import kr.co.marketry.domain.notification.properties.MarketryProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class TelegramImageLegacySettingServiceTest {
    private final UserPreferenceRepository preferences = mock(UserPreferenceRepository.class);
    private final DefaultPreferenceRepository defaultPreferences = mock(DefaultPreferenceRepository.class);
    private final CustomSectorRepository sectors = mock(CustomSectorRepository.class);
    private final CustomValueTierThresholdService tiers = mock(CustomValueTierThresholdService.class);
    private final TelegramImageLegacySettingService service = new TelegramImageLegacySettingService(
            preferences,
            defaultPreferences,
            sectors,
            tiers,
            new MarketryProperties("http://localhost", 7L, 8L),
            new ObjectMapper());

    @Test
    void 렌더러_소유자_설정과_발행된_업종_제외_경로를_읽는다() {
        UserPreference owner = UserPreference.createEmpty(7L);
        UUID stableKey = UUID.fromString("b8993daa-26f1-4c1d-b09c-a2b03b2d4709");
        owner.overwrite("{\"korea.marketry.boxSizeMarketCapRatio\":45,\"korea.marketry.sectorFilterEnabled\":false,"
                + "\"korea.marketry.excludedSectorKeys\":[\"" + stableKey + "\"],\"korea.mine.topPickCount\":3}");
        CustomSector parent = CustomSector.createParent(8L, ClassificationMarket.KOREA, "금융");
        ReflectionTestUtils.setField(parent, "id", 10L);
        CustomSector child = CustomSector.createChild(8L, "지주", parent, stableKey);
        ReflectionTestUtils.setField(child, "id", 11L);
        child.exclude();
        when(preferences.findById(7L)).thenReturn(Optional.of(owner));
        when(sectors.findAllByUserIdAndMarket(8L, ClassificationMarket.KOREA)).thenReturn(List.of(parent, child));
        when(tiers.getValueTiers(7L)).thenReturn(List.of(new CustomValueTierItem(1L, "대형주", 0L, false)));

        TelegramImageLegacySettingService.Response response = service.find();

        assertThat(response.preferences())
                .containsEntry("korea.marketry.boxSizeMarketCapRatio", 45)
                .containsEntry("korea.marketry.sectorFilterEnabled", false)
                .doesNotContainKey("korea.mine.topPickCount");
        assertThat(response.excludedSectors()).containsExactly(List.of(stableKey.toString(), "금융 > 지주"));
        assertThat(response.tiers()).extracting(CustomValueTierItem::label).containsExactly("대형주");
    }

    @Test
    void 저장된_MARKETRY_기본값이_소유자_개인값보다_캡처에_우선한다() {
        UUID stableKey = UUID.fromString("b8993daa-26f1-4c1d-b09c-a2b03b2d4709");
        UserPreference owner = UserPreference.createEmpty(7L);
        owner.overwrite("{\"korea.marketry.boxSizeMarketCapRatio\":45,\"korea.marketry.excludedSectorKeys\":[]}");
        DefaultPreference defaults = DefaultPreference.create();
        defaults.update("{\"marketry\":{\"boxSizeMarketCapRatio\":80,\"excludedSectorKeys\":[\"" + stableKey + "\"]}}");
        CustomSector sector = CustomSector.createParent(8L, ClassificationMarket.KOREA, "금융");
        ReflectionTestUtils.setField(sector, "id", 10L);
        ReflectionTestUtils.setField(sector, "stableKey", stableKey);
        when(preferences.findById(7L)).thenReturn(Optional.of(owner));
        when(defaultPreferences.findById(1L)).thenReturn(Optional.of(defaults));
        when(sectors.findAllByUserIdAndMarket(8L, ClassificationMarket.KOREA)).thenReturn(List.of(sector));
        when(tiers.getValueTiers(7L)).thenReturn(List.of());

        TelegramImageLegacySettingService.Response response = service.findForCapture();

        assertThat(response.preferences()).containsEntry("boxSizeMarketCapRatio", 80);
        assertThat(response.preferences()).doesNotContainKey("stockLabelModeIndex");
        assertThat(response.excludedSectors()).containsExactly(List.of(stableKey.toString(), "금융"));
        verify(preferences, never()).findById(7L);
    }

    @Test
    void 캡처_발송값에_한국_MARKETRY_지도_태그를_넣는다() {
        DefaultPreference defaults = DefaultPreference.create();
        defaults.update("{\"marketry\":{\"korea.sectorTags\":{\"S1\":2}}}");
        when(defaultPreferences.findById(1L)).thenReturn(Optional.of(defaults));
        when(sectors.findAllByUserIdAndMarket(8L, ClassificationMarket.KOREA)).thenReturn(List.of());
        when(tiers.getValueTiers(7L)).thenReturn(List.of());

        TelegramImageLegacySettingService.Response response = service.findForCapture();

        assertThat(response.preferences()).containsEntry("sectorTags", Map.of("S1", 2));
    }
}
