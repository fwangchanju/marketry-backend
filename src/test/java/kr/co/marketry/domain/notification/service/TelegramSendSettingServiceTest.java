package kr.co.marketry.domain.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.domain.notification.dto.TelegramSendPlan;
import kr.co.marketry.domain.notification.dto.TelegramSendSettingRequest;
import kr.co.marketry.domain.notification.dto.TelegramSendSettingResponse;
import kr.co.marketry.domain.notification.entity.TelegramSendSetting;
import kr.co.marketry.domain.notification.properties.TelegramProperties;
import kr.co.marketry.domain.notification.repository.TelegramSendSettingRepository;
import kr.co.marketry.domain.view.enums.AverageMode;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class TelegramSendSettingServiceTest {

    private final TelegramSendSettingRepository repository = mock(TelegramSendSettingRepository.class);
    private final TelegramProperties properties =
            new TelegramProperties("token", "chat", "developer", 5, 30, 15, AverageMode.SIMPLE, true);
    private final TelegramSendSettingService service = new TelegramSendSettingService(repository, properties);

    TelegramSendSettingServiceTest() {
        ReflectionTestUtils.setField(service, "startHour", 8);
        ReflectionTestUtils.setField(service, "endHour", 20);
        ReflectionTestUtils.setField(service, "collectIntervalMinutes", 5);
    }

    @Test
    void 저장된_설정이_없으면_꺼짐이고_시각은_서버_설정값이다() {
        when(repository.findById(TelegramSendSetting.SINGLETON_ID)).thenReturn(Optional.empty());

        TelegramSendPlan plan = service.current();

        assertThat(plan)
                .isEqualTo(
                        new TelegramSendPlan(false, 5, 30, EnumSet.of(Country.KR, Country.JP, Country.TW, Country.US)));
    }

    @Test
    void 저장된_설정이_있으면_그_값을_쓴다() {
        TelegramSendSetting setting = TelegramSendSetting.create();
        setting.update(true, 15, 60);
        when(repository.findById(TelegramSendSetting.SINGLETON_ID)).thenReturn(Optional.of(setting));

        TelegramSendPlan plan = service.current();

        assertThat(plan)
                .isEqualTo(
                        new TelegramSendPlan(true, 15, 60, EnumSet.of(Country.KR, Country.JP, Country.TW, Country.US)));
    }

    @Test
    void 처음_저장하면_행을_만들고_저장된_값을_돌려준다() {
        when(repository.findById(TelegramSendSetting.SINGLETON_ID)).thenReturn(Optional.empty());
        when(repository.save(any(TelegramSendSetting.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TelegramSendSettingResponse response = service.update(new TelegramSendSettingRequest(true, 5, 30, null));

        assertThat(response.enabled()).isTrue();
        assertThat(response.saved()).isTrue();
        assertThat(response.sectorSendMinute()).isEqualTo(5);
        assertThat(response.sectorSendIntervalMinutes()).isEqualTo(30);
        assertThat(response.defaultSectorSendIntervalMinutes()).isEqualTo(30);
    }

    @Test
    void 수집_간격의_배수가_아닌_발송_간격은_저장하지_않는다() {
        assertThatThrownBy(() -> service.update(new TelegramSendSettingRequest(true, 5, 12, null)))
                .isInstanceOf(BadRequestException.class);

        verify(repository, never()).save(any());
    }

    @Test
    void 수집_간격의_배수가_아닌_발송_시작_분은_저장하지_않는다() {
        assertThatThrownBy(() -> service.update(new TelegramSendSettingRequest(true, 7, 30, null)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void 저장된_행이_없을_때_조회는_저장_안_됨과_기본값을_돌려준다() {
        when(repository.findById(TelegramSendSetting.SINGLETON_ID)).thenReturn(Optional.empty());

        TelegramSendSettingResponse response = service.find();

        assertThat(response.saved()).isFalse();
        assertThat(response.enabled()).isFalse();
        assertThat(response.sectorSendMinute()).isEqualTo(5);
        assertThat(response.sectorSendIntervalMinutes()).isEqualTo(30);
        assertThat(response.updatedAt()).isNull();
    }

    @Test
    void 고른_나라만_보내고_전체를_꺼도_고른_나라는_남는다() {
        TelegramSendSetting setting = TelegramSendSetting.create();
        when(repository.findById(TelegramSendSetting.SINGLETON_ID)).thenReturn(Optional.of(setting));
        when(repository.save(any(TelegramSendSetting.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.update(new TelegramSendSettingRequest(true, 5, 30, Set.of(Country.KR, Country.US)));

        assertThat(service.current().sends(Country.KR)).isTrue();
        assertThat(service.current().sends(Country.US)).isTrue();
        assertThat(service.current().sends(Country.JP)).isFalse();
        assertThat(service.current().sends(Country.TW)).isFalse();

        // 나라를 보내지 않는 옛 화면이 전체만 꺼도 고른 나라는 그대로다.
        TelegramSendSettingResponse response = service.update(new TelegramSendSettingRequest(false, 5, 30, null));

        assertThat(service.current().sends(Country.KR)).isFalse();
        assertThat(response.countries()).containsExactlyInAnyOrder(Country.KR, Country.US);
    }
}
