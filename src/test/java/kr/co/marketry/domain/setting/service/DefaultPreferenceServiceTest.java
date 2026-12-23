package kr.co.marketry.domain.setting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Optional;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.domain.setting.entity.DefaultPreference;
import kr.co.marketry.domain.setting.repository.DefaultPreferenceRepository;
import org.junit.jupiter.api.Test;

class DefaultPreferenceServiceTest {
    private final DefaultPreferenceRepository repository = mock(DefaultPreferenceRepository.class);
    private final DefaultPreferenceService service = new DefaultPreferenceService(repository, new ObjectMapper());

    @Test
    void MARKETRY와_거래소_기본값을_각각_저장한다() {
        Map<String, Object> payload = Map.of(
                "marketry", Map.of("boxSizeMarketCapRatio", 60, "excludedSectorKeys", java.util.List.of("key-1")),
                "exchange", Map.of("boxSizeMarketCapRatio", 35, "excludedSectorNames", java.util.List.of("금융 > 은행")));
        when(repository.findById(1L)).thenReturn(Optional.empty());
        when(repository.save(any(DefaultPreference.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> saved = service.update(payload);

        assertThat(saved).isEqualTo(payload);
    }

    @Test
    void 그룹명_앞_링크_아이콘_켜기는_참거짓만_저장한다() {
        Map<String, Object> payload = Map.of(
                "marketry", Map.of("sectorLinkIconEnabled", false), "mine", Map.of("sectorLinkIconEnabled", true));
        when(repository.findById(1L)).thenReturn(Optional.empty());
        when(repository.save(any(DefaultPreference.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.update(payload)).isEqualTo(payload);
        assertThatThrownBy(() -> service.update(Map.of("marketry", Map.of("sectorLinkIconEnabled", "off"))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void 거래소_기본값에_MARKETRY_제외_키를_넣을_수_없다() {
        Map<String, Object> payload = Map.of("exchange", Map.of("excludedSectorKeys", java.util.List.of("key-1")));

        assertThatThrownBy(() -> service.update(payload)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void 박스_크기_비율은_0에서_100_사이의_정수만_저장한다() {
        Map<String, Object> payload = Map.of("marketry", Map.of("boxSizeMarketCapRatio", 101));

        assertThatThrownBy(() -> service.update(payload)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void 옛_일본_미국_기본값은_받지_않는다() {
        assertThatThrownBy(() -> service.update(Map.of("japan", Map.of("topPickCount", 2))))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(Map.of("usa", Map.of("topPickCount", 2))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void 한국_기본값에는_일본_전용_키를_넣을_수_없다() {
        assertThatThrownBy(() -> service.update(Map.of("marketry", Map.of("maxDepth", 2))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void 내_기준과_공통_설정과_국가별_시가총액을_저장한다() {
        Map<String, Object> payload = Map.of(
                "marketry",
                        Map.of(
                                "tierRangeMinValue",
                                1_000_000_000_000L,
                                "japan.tierRangeMinValue",
                                0,
                                "usa.tierRangeMaxValue",
                                10_000_000_000L),
                "mine",
                        Map.of(
                                "boxSizeMarketCapRatio",
                                40,
                                "taiwan.tierRangeMinValue",
                                30_000_000_000L,
                                "colorCustomOn",
                                true),
                "common", Map.of("stockChartTrigger", "doubleClick", "stockPopupOnHover", false));
        when(repository.findById(1L)).thenReturn(Optional.empty());
        when(repository.save(any(DefaultPreference.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.update(payload)).isEqualTo(payload);
    }

    @Test
    void 국가별_시가총액은_정해진_국가와_항목만_받는다() {
        assertThatThrownBy(() -> service.update(Map.of("marketry", Map.of("china.tierRangeMinValue", 0))))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(Map.of("marketry", Map.of("japan.boxSizeMarketCapRatio", 40))))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(Map.of("marketry", Map.of("japan.tierRangeMinValue", -1))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void 나라별_지도_태그를_MARKETRY와_거래소_기본값에_저장한다() {
        Map<String, Object> payload = Map.of(
                "marketry", Map.of("korea.sectorTags", Map.of("b8993daa-26f1-4c1d-b09c-a2b03b2d4709", 2)),
                "exchange", Map.of("japan.sectorTags", Map.of("S1", 0, "S2", 4)));
        when(repository.findById(1L)).thenReturn(Optional.empty());
        when(repository.save(any(DefaultPreference.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.update(payload)).isEqualTo(payload);
    }

    @Test
    void 내_기준과_모르는_국가와_범위_밖_태그는_받지_않는다() {
        assertThatThrownBy(() -> service.update(Map.of("mine", Map.of("korea.sectorTags", Map.of("k", 0)))))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(Map.of("marketry", Map.of("china.sectorTags", Map.of("k", 0)))))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(Map.of("marketry", Map.of("korea.sectorTags", Map.of("k", 5)))))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(Map.of("marketry", Map.of("korea.sectorTags", java.util.List.of("k")))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void 내_기준에는_그룹_제외를_넣을_수_없고_공통_설정은_정해진_값만_받는다() {
        assertThatThrownBy(() -> service.update(Map.of("mine", Map.of("excludedSectorKeys", java.util.List.of("k")))))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(Map.of("common", Map.of("stockChartTrigger", "hover"))))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(Map.of("common", Map.of("boxSizeMarketCapRatio", 40))))
                .isInstanceOf(BadRequestException.class);
    }
}
