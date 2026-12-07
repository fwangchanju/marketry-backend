package kr.co.marketry.domain.stock.client;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 시험용 가짜 시세 출처. 수집기 시험이 특정 출처에 묶이지 않게 공통 창구를 흉내 낸다. */
public final class QuoteSourceFixtures {
    public static final int BATCH_SIZE = 20;

    private QuoteSourceFixtures() {}

    /** 이름이 "fake"이고 한 번에 20개씩 받는 가짜 출처. */
    public static QuoteSource mockSource() {
        QuoteSource source = mock(QuoteSource.class);
        when(source.sourceName()).thenReturn("fake");
        when(source.maxBatchSize()).thenReturn(BATCH_SIZE);
        return source;
    }
}
