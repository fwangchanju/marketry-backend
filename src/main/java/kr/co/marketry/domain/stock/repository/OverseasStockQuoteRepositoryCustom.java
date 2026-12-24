package kr.co.marketry.domain.stock.repository;

import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.stock.dto.DayFlow;

public interface OverseasStockQuoteRepositoryCustom {
    List<LocalDateTime> findSnapshotTimes(String market);

    /** 두 시각 사이(양 끝 포함)에 저장된 종목별 등락률. */
    List<DayFlow.Point> findFlowPoints(String market, LocalDateTime from, LocalDateTime to);
}
