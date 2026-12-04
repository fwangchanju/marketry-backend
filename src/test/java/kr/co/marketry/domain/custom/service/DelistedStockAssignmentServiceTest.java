package kr.co.marketry.domain.custom.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.co.marketry.domain.custom.entity.CustomStockSector;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import kr.co.marketry.domain.custom.repository.CustomStockSectorRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DelistedStockAssignmentServiceTest {
    private final CustomStockSectorRepository repository = mock(CustomStockSectorRepository.class);
    private final ClassifiableStocks classifiableStocks = mock(ClassifiableStocks.class);
    private final DelistedStockAssignmentService service =
            new DelistedStockAssignmentService(repository, classifiableStocks);

    @Test
    @SuppressWarnings("unchecked")
    void 지수에서_빠진_종목의_배정만_모든_사용자에서_지운다() {
        CustomStockSector aesAdmin = assignment(1L, "AES", ClassificationMarket.USA);
        CustomStockSector aesPublished = assignment(900000L, "AES", ClassificationMarket.USA);
        CustomStockSector aapl = assignment(1L, "AAPL", ClassificationMarket.USA);
        when(repository.findAllByMarket(ClassificationMarket.USA)).thenReturn(List.of(aesAdmin, aesPublished, aapl));
        when(repository.findAllByMarket(ClassificationMarket.JAPAN)).thenReturn(List.of());
        when(classifiableStocks.canClassify(ClassificationMarket.USA, "AAPL")).thenReturn(true);

        assertThat(service.removeForAllUsers()).isEqualTo(2);

        ArgumentCaptor<Iterable<CustomStockSector>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(repository).deleteAll(captor.capture());
        assertThat(captor.getValue()).containsExactlyInAnyOrder(aesAdmin, aesPublished);
    }

    @Test
    void 한국_배정은_보지_않는다() {
        when(repository.findAllByMarket(any())).thenReturn(List.of());

        service.removeForAllUsers();

        verify(repository, never()).findAllByMarket(ClassificationMarket.KOREA);
    }

    @Test
    void 지울_배정이_없으면_아무것도_지우지_않는다() {
        when(repository.findAllByMarket(ClassificationMarket.USA))
                .thenReturn(List.of(assignment(1L, "AAPL", ClassificationMarket.USA)));
        when(repository.findAllByMarket(ClassificationMarket.JAPAN)).thenReturn(List.of());
        when(classifiableStocks.canClassify(ClassificationMarket.USA, "AAPL")).thenReturn(true);

        assertThat(service.removeForAllUsers()).isZero();
        verify(repository, never()).deleteAll(any());
    }

    private static CustomStockSector assignment(Long userId, String stockCode, ClassificationMarket market) {
        return CustomStockSector.create(userId, market, stockCode, 10L);
    }
}
