package kr.co.marketry.domain.stock.service;

import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.dto.DayFlow;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import kr.co.marketry.domain.stock.repository.SectorPriceSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 하루 안의 시각 구간에 저장된 종목별 등락률을 한 번에 준다. */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DayFlowService {
    private final SectorPriceSnapshotRepository sectorPriceSnapshotRepository;
    private final OverseasStockQuoteRepository overseasStockQuoteRepository;

    public DayFlow findKorea(LocalDateTime from, LocalDateTime to) {
        validateSameDay(from, to);
        return DayFlow.from(
                sectorPriceSnapshotRepository.findFlowPoints(List.of(Market.KOSPI, Market.KOSDAQ), from, to));
    }

    public DayFlow findOverseas(String market, LocalDateTime from, LocalDateTime to) {
        validateSameDay(from, to);
        return DayFlow.from(overseasStockQuoteRepository.findFlowPoints(market, from, to));
    }

    // 여러 날을 한 번에 읽으면 줄 수가 크게 늘어난다. 하루 안의 구간만 받는다.
    private void validateSameDay(LocalDateTime from, LocalDateTime to) {
        if (from.isAfter(to) || !from.toLocalDate().equals(to.toLocalDate())) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT);
        }
    }
}
