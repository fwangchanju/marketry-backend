package kr.co.marketry.domain.stock.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import kr.co.marketry.domain.notification.listener.EscalationPublisher;
import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse;
import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse.Indicator;
import kr.co.marketry.domain.stock.enums.OvernightIndicator;
import kr.co.marketry.domain.stock.service.OvernightIndicatorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OvernightIndicatorSchedulerTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 31);

    private final OvernightIndicatorService service = mock(OvernightIndicatorService.class);
    private final EscalationPublisher publisher = mock(EscalationPublisher.class);
    private final OvernightIndicatorScheduler scheduler = new OvernightIndicatorScheduler(service, publisher);

    @BeforeEach
    void setUp() {
        Indicator nvidia = new Indicator(OvernightIndicator.NVIDIA, null, null, null, null, List.of());
        when(service.findLatest())
                .thenReturn(new OvernightIndicatorsResponse(
                        Instant.EPOCH, Instant.EPOCH, Instant.EPOCH, Instant.EPOCH, List.of(nvidia)));
        when(service.findMissing()).thenReturn(List.of(OvernightIndicator.SP500_FUTURES));
    }

    @Test
    void HOME이_비어_있으면_바로_한_번_알린다() {
        when(service.findLatest()).thenReturn(OvernightIndicatorsResponse.empty());

        scheduler.refresh(TODAY);
        scheduler.refresh(TODAY);

        verify(publisher).report(any(), any());
    }

    @Test
    void 일부만_못_받으면_세_번_이어질_때_알린다() {
        scheduler.refresh(TODAY);
        scheduler.refresh(TODAY);
        verify(publisher, never()).report(any(), any());

        scheduler.refresh(TODAY);
        verify(publisher).report(any(), any());
    }

    @Test
    void 못_받은_지표가_있을_때만_다시_받는다() {
        scheduler.retryMissing();
        verify(service).refresh();

        when(service.findMissing()).thenReturn(List.of());
        scheduler.retryMissing();
        verify(service).refresh();
    }
}
