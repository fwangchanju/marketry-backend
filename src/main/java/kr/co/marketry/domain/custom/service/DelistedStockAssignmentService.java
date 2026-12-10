package kr.co.marketry.domain.custom.service;

import java.util.ArrayList;
import java.util.List;
import kr.co.marketry.domain.custom.entity.CustomStockSector;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import kr.co.marketry.domain.custom.repository.CustomStockSectorRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 일본·미국 지수에서 빠진 종목의 업종 배정을 모든 사용자(MARKETRY 발행 계정 포함)에서 지운다. 종목 목록은 배포로만 바뀌므로 서버가 켜질 때 한 번 돈다.
 *
 * <p>2026-12-02 S&amp;P 500에서 빠진 AES가 목록에서는 없어졌는데 배정은 남아, 화면에서 보이지도 지울 수도 없었다. 저장해 둔 지난 버전은 건드리지
 * 않는다. 그 버전을 되돌리면 빠진 종목 배정이 다시 생기고, 다음에 서버가 켜질 때 다시 지운다. 한국은 거래 정지·상장 폐지 종목을 따로 다루므로 대상이
 * 아니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DelistedStockAssignmentService {
    private static final List<ClassificationMarket> MARKETS =
            List.of(ClassificationMarket.JAPAN, ClassificationMarket.USA, ClassificationMarket.TAIWAN);

    private final CustomStockSectorRepository customStockSectorRepository;
    private final ClassifiableStocks classifiableStocks;

    @Transactional
    public int removeForAllUsers() {
        List<CustomStockSector> delisted = new ArrayList<>();
        for (ClassificationMarket market : MARKETS) {
            for (CustomStockSector assignment : customStockSectorRepository.findAllByMarket(market)) {
                if (classifiableStocks.canClassify(market, assignment.getStockCode())) {
                    continue;
                }
                delisted.add(assignment);
            }
        }
        if (delisted.isEmpty()) {
            return 0;
        }
        customStockSectorRepository.deleteAll(delisted);
        log.info(
                "[지수 제외 종목 배정 삭제] 건수={} 종목={}",
                delisted.size(),
                delisted.stream()
                        .map(CustomStockSector::getStockCode)
                        .distinct()
                        .sorted()
                        .toList());
        return delisted.size();
    }
}
