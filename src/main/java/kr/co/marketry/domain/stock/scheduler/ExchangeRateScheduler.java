package kr.co.marketry.domain.stock.scheduler;

import kr.co.marketry.domain.stock.service.ExchangeRateService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 환율을 매시 25분에 다시 받는다. 같은 야후를 쓰는 미국(2·7분)·일본(3·8분) 수집과 겹치지 않게 했다. 서버 시작 때는 StartupRunner가 한 번 받는다. */
@Component
@RequiredArgsConstructor
public class ExchangeRateScheduler {
    private final ExchangeRateService exchangeRateService;

    @Scheduled(cron = "${exchange-rate.cron:0 25 * * * *}", zone = "Asia/Seoul")
    public void refresh() {
        exchangeRateService.refresh();
    }
}
