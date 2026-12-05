package kr.co.marketry.domain.stock.controller;

import java.util.Map;
import kr.co.marketry.domain.stock.service.ExchangeRateService;
import kr.co.marketry.domain.stock.service.ExchangeRateService.ExchangeRate;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 해외 화폐의 원화 환율. 시세처럼 모두에게 보인다. 아직 받지 못한 시장은 빠진다.
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ExchangeRateController {
    private final ExchangeRateService exchangeRateService;

    @GetMapping("/exchange-rates")
    public Map<String, ExchangeRate> findRates() {
        return exchangeRateService.findRates();
    }
}
