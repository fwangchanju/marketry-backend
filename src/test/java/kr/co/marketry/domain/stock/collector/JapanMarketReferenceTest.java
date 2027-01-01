package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class JapanMarketReferenceTest {

    @Test
    void 화면_종목은_500개이고_모두_시세를_받는_종목이다() {
        assertThat(JapanMarketReference.screenNames()).hasSize(500).containsEntry("9432", "NTT");
        assertThat(JapanMarketReference.constituentCodes())
                .containsAll(JapanMarketReference.screenNames().keySet());
    }
}
