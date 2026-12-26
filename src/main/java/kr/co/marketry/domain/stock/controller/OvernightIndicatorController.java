package kr.co.marketry.domain.stock.controller;

import kr.co.marketry.domain.stock.dto.OvernightIndicatorsResponse;
import kr.co.marketry.domain.stock.service.OvernightIndicatorService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// HOME의 간밤 지표. 시세처럼 모두에게 보인다.
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class OvernightIndicatorController {
    private final OvernightIndicatorService overnightIndicatorService;

    @GetMapping("/overnight-indicators")
    public OvernightIndicatorsResponse findLatest() {
        return overnightIndicatorService.findLatest();
    }
}
