package kr.co.marketry.domain.stock.service;

import java.util.Map;
import java.util.stream.Collectors;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.collector.UsaConstituents;
import kr.co.marketry.domain.stock.collector.UsaConstituents.Constituent;
import kr.co.marketry.domain.stock.entity.UsaStockKoreanName;
import kr.co.marketry.domain.stock.repository.UsaStockKoreanNameRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UsaStockKoreanNameService {
    private final UsaStockKoreanNameRepository repository;
    private final UsaConstituents constituents;

    /** 관리자가 정한 이름이 먼저고, 없으면 종목 목록에 적힌 처음 이름을 쓴다. */
    @Transactional(readOnly = true)
    public Map<String, String> findAll() {
        Map<String, String> names = constituents.all().stream()
                .filter(constituent -> constituent.koreanName() != null)
                .collect(Collectors.toMap(Constituent::symbol, Constituent::koreanName));
        repository.findAll().forEach(name -> names.put(name.getSymbol(), name.getKoreanName()));
        return names;
    }

    @Transactional
    public void update(String symbol, String koreanName) {
        if (!CountryRules.USA.isValidStockCode(symbol)
                || koreanName == null
                || koreanName.isBlank()
                || koreanName.trim().length() > 100) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT);
        }
        String value = koreanName.trim();
        UsaStockKoreanName entry =
                repository.findById(symbol).orElseGet(() -> UsaStockKoreanName.create(symbol, value));
        entry.update(value);
        repository.save(entry);
    }
}
