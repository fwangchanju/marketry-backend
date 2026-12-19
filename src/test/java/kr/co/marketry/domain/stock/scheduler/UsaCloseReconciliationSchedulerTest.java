package kr.co.marketry.domain.stock.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import kr.co.marketry.domain.stock.collector.UsaCloseReconciler;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class UsaCloseReconciliationSchedulerTest {
    @Test
    void 한국_낮_열두_시에는_전날인_미국_거래일_종가를_확인한다() {
        var reconciler = mock(UsaCloseReconciler.class);
        var scheduler = new UsaCloseReconciliationScheduler(reconciler, mock(ApplicationEventPublisher.class));

        scheduler.reconcileNoon(LocalDateTime.of(2026, 11, 28, 12, 0));

        verify(reconciler).reconcile(LocalDate.of(2026, 11, 27));
    }

    @Test
    void 마지막_시도_전에_남은_종목이_있어도_알리지_않고_다음_시도를_기다린다() {
        var reconciler = mock(UsaCloseReconciler.class);
        var events = mock(ApplicationEventPublisher.class);
        when(reconciler.reconcile(any())).thenReturn(new UsaCloseReconciler.Result(499, List.of("HUBB")));
        var scheduler = new UsaCloseReconciliationScheduler(reconciler, events);

        scheduler.reconcileNoon(LocalDateTime.of(2026, 11, 28, 13, 40));

        verify(events, never()).publishEvent((Object) any());
    }

    @Test
    void 마지막_시도에도_남은_종목이_있으면_한_번_알린다() {
        var reconciler = mock(UsaCloseReconciler.class);
        var events = mock(ApplicationEventPublisher.class);
        when(reconciler.reconcile(any())).thenReturn(new UsaCloseReconciler.Result(499, List.of("HUBB")));
        var scheduler = new UsaCloseReconciliationScheduler(reconciler, events);

        scheduler.reconcileNoon(LocalDateTime.of(2026, 11, 28, 13, 50));

        verify(events, times(1)).publishEvent((Object) any());
    }

    @Test
    void 종가_줄이_없는_휴장일처럼_할_일이_없으면_알리지_않는다() {
        var reconciler = mock(UsaCloseReconciler.class);
        var events = mock(ApplicationEventPublisher.class);
        when(reconciler.reconcile(any())).thenReturn(new UsaCloseReconciler.Result(0, List.of()));
        var scheduler = new UsaCloseReconciliationScheduler(reconciler, events);

        scheduler.reconcileNoon(LocalDateTime.of(2026, 11, 27, 13, 50));

        verify(events, never()).publishEvent((Object) any());
    }

    @Test
    void 첫_시도에는_전_거래일에_남은_종목을_다시_확인하고_남으면_바로_알린다() {
        var reconciler = mock(UsaCloseReconciler.class);
        var events = mock(ApplicationEventPublisher.class);
        LocalDate friday = LocalDate.of(2026, 12, 11);
        LocalDate monday = LocalDate.of(2026, 12, 14);
        when(reconciler.previousCloseDate(monday)).thenReturn(Optional.of(friday));
        when(reconciler.reconcile(friday)).thenReturn(new UsaCloseReconciler.Result(68, List.of("META")));
        when(reconciler.reconcile(monday)).thenReturn(new UsaCloseReconciler.Result(400, List.of("ABNB")));
        var scheduler = new UsaCloseReconciliationScheduler(reconciler, events);

        scheduler.reconcileNoon(LocalDateTime.of(2026, 12, 15, 12, 0));

        verify(reconciler).reconcile(friday);
        verify(reconciler).reconcile(monday);
        verify(events, times(1)).publishEvent((Object) any());
    }

    @Test
    void 전_거래일이_다_확인됐으면_재확인에서_알리지_않는다() {
        var reconciler = mock(UsaCloseReconciler.class);
        var events = mock(ApplicationEventPublisher.class);
        when(reconciler.previousCloseDate(any())).thenReturn(Optional.of(LocalDate.of(2026, 12, 16)));
        when(reconciler.reconcile(any())).thenReturn(new UsaCloseReconciler.Result(0, List.of()));
        var scheduler = new UsaCloseReconciliationScheduler(reconciler, events);

        scheduler.reconcileNoon(LocalDateTime.of(2026, 12, 18, 12, 0));

        verify(events, never()).publishEvent((Object) any());
    }

    @Test
    void 첫_시도가_아니면_전_거래일을_다시_확인하지_않는다() {
        var reconciler = mock(UsaCloseReconciler.class);
        when(reconciler.reconcile(any())).thenReturn(new UsaCloseReconciler.Result(0, List.of()));
        var scheduler = new UsaCloseReconciliationScheduler(reconciler, mock(ApplicationEventPublisher.class));

        scheduler.reconcileNoon(LocalDateTime.of(2026, 12, 18, 12, 10));

        verify(reconciler, never()).previousCloseDate(any());
    }

    @Test
    void 전_거래일_재확인이_실패해도_그날_확인은_이어서_한다() {
        var reconciler = mock(UsaCloseReconciler.class);
        when(reconciler.previousCloseDate(any())).thenThrow(new IllegalStateException("DB"));
        when(reconciler.reconcile(any())).thenReturn(new UsaCloseReconciler.Result(0, List.of()));
        var scheduler = new UsaCloseReconciliationScheduler(reconciler, mock(ApplicationEventPublisher.class));

        scheduler.reconcileNoon(LocalDateTime.of(2026, 12, 18, 12, 0));

        verify(reconciler).reconcile(LocalDate.of(2026, 12, 17));
    }
}
