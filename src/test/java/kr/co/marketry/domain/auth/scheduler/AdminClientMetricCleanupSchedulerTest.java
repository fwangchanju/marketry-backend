package kr.co.marketry.domain.auth.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.EscalateException;
import kr.co.marketry.domain.auth.repository.AdminDashboardMetricRepository;
import kr.co.marketry.domain.auth.service.LoginFunnelService;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AdminClientMetricCleanupSchedulerTest {

    @Test
    void 정리에_실패하면_예외를_던지지_않고_알린다() {
        // given
        var repository = mock(AdminDashboardMetricRepository.class);
        var publisher = mock(EscalationPublisher.class);
        doThrow(new IllegalStateException("db down")).when(repository).purgeBefore(any());
        var scheduler = new AdminClientMetricCleanupScheduler(repository, mock(LoginFunnelService.class), publisher);

        // when
        scheduler.purgeOldMetrics();

        // then
        var reported = ArgumentCaptor.forClass(EscalateException.class);
        verify(publisher).report(anyString(), reported.capture());
        assertThat(reported.getValue().getErrorCode()).isEqualTo(ErrorCode.CLIENT_METRIC_CLEANUP_FAILED);
    }
}
