package kr.co.marketry.domain.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.stock.entity.MarketOverviewSnapshot;
import kr.co.marketry.domain.stock.repository.MarketOverviewSnapshotRepository;
import kr.co.marketry.domain.view.dto.MarketOverviewItem;
import org.junit.jupiter.api.Test;

class MarketQueryServiceTest {

    private static final LocalDateTime TIME = LocalDateTime.of(2026, 12, 30, 15, 30);

    private final MarketOverviewSnapshotRepository repository = mock(MarketOverviewSnapshotRepository.class);
    private final MarketQueryService service = new MarketQueryService(repository);

    @Test
    void 최신_시각의_지수만_코스피_코스닥_순서로_반환한다() {
        MarketOverviewSnapshot kosdaq = snapshot(Market.KOSDAQ, "2.0");
        MarketOverviewSnapshot kospi = snapshot(Market.KOSPI, "1.0");
        when(repository.findFirstByOrderBySnapshotTimeDesc()).thenReturn(Optional.of(kosdaq));
        when(repository.findBySnapshotTime(TIME)).thenReturn(List.of(kosdaq, kospi));

        var overviews = service.getMarketSummary().marketOverviews();

        assertThat(overviews.snapshotTime()).isEqualTo(TIME);
        assertThat(overviews.items())
                .extracting(MarketOverviewItem::market)
                .containsExactly(Market.KOSPI, Market.KOSDAQ);
        assertThat(overviews.items())
                .extracting(MarketOverviewItem::changeRate)
                .containsExactly(new BigDecimal("1.0"), new BigDecimal("2.0"));
        // 1분마다 불리는 자료라 지난 날짜의 지수까지 읽지 않는다.
        verify(repository).findFirstByOrderBySnapshotTimeDesc();
        verify(repository).findBySnapshotTime(TIME);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void 저장된_지수가_없으면_빈_응답을_반환한다() {
        when(repository.findFirstByOrderBySnapshotTimeDesc()).thenReturn(Optional.empty());

        var overviews = service.getMarketSummary().marketOverviews();

        assertThat(overviews.snapshotTime()).isNull();
        assertThat(overviews.items()).isEmpty();
    }

    private MarketOverviewSnapshot snapshot(Market market, String changeRate) {
        return MarketOverviewSnapshot.create(
                market,
                TIME,
                BigDecimal.TEN,
                BigDecimal.ONE,
                new BigDecimal(changeRate),
                BigDecimal.TEN,
                "정규장",
                1,
                1,
                0,
                0,
                0,
                TIME);
    }
}
