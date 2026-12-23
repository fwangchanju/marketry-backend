package kr.co.marketry.domain.mine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.co.marketry.domain.mine.entity.MineStockSector;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineStockSectorRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DelistedStockAssignmentServiceTest {
    private final MineStockSectorRepository repository = mock(MineStockSectorRepository.class);
    private final ClassifiableStocks classifiableStocks = mock(ClassifiableStocks.class);
    private final DelistedStockAssignmentService service =
            new DelistedStockAssignmentService(repository, classifiableStocks);

    @Test
    @SuppressWarnings("unchecked")
    void 지수에서_빠진_종목의_배정만_모든_사용자에서_지운다() {
        MineStockSector aesAdmin = assignment(1L, "AES", ClassificationMarket.USA);
        MineStockSector aesPublished = assignment(900000L, "AES", ClassificationMarket.USA);
        MineStockSector aapl = assignment(1L, "AAPL", ClassificationMarket.USA);
        when(repository.findAllByMarket(ClassificationMarket.USA)).thenReturn(List.of(aesAdmin, aesPublished, aapl));
        when(repository.findAllByMarket(ClassificationMarket.JAPAN)).thenReturn(List.of());
        when(classifiableStocks.canClassify(ClassificationMarket.USA, "AAPL")).thenReturn(true);

        assertThat(service.removeForAllUsers()).isEqualTo(2);

        ArgumentCaptor<Iterable<MineStockSector>> captor = ArgumentCaptor.forClass(Iterable.class);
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

    private static MineStockSector assignment(Long userId, String stockCode, ClassificationMarket market) {
        return MineStockSector.create(userId, market, stockCode, 10L);
    }
}
