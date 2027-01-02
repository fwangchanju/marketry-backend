package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.domain.stock.client.BankOfKoreaClient;
import kr.co.marketry.domain.stock.client.PolicyRateClient;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import org.junit.jupiter.api.Test;

class PolicyRateCollectorTest {
    private static final MarketEvent FOMC = release(MarketEventKind.FOMC, "2027-01-27");
    private static final MarketEvent ECB = release(MarketEventKind.ECB, "2027-02-04");
    private static final MarketEvent BOJ = release(MarketEventKind.BOJ, "2027-01-22");
    private static final MarketEvent BOK = release(MarketEventKind.BOK, "2027-01-14");

    private final PolicyRateClient client = mock(PolicyRateClient.class);
    private final BankOfKoreaClient bankOfKoreaClient = mock(BankOfKoreaClient.class);
    private final PolicyRateCollector collector = new PolicyRateCollector(client, bankOfKoreaClient);

    @Test
    void 발표_전에는_지금_금리만_있다() {
        assertRate(FOMC, null, "4.25");
        assertRate(ECB, null, "2.75");
        assertRate(BOJ, null, "1.5");
        assertRate(BOK, null, "3.25");
    }

    @Test
    void 발표문이_아직_없으면_바꾸지_않는다() {
        when(client.find(anyString())).thenReturn(Optional.empty());

        collector.collect(FOMC);
        collector.collect(ECB);
        collector.collect(BOJ);

        assertRate(FOMC, null, "4.25");
        assertRate(ECB, null, "2.75");
        assertRate(BOJ, null, "1.5");
    }

    @Test
    void 연준은_범위의_위쪽_금리를_읽고_다음_회의의_지금_금리도_바뀐다() {
        // 붙임표가 보통 글자일 때도, 줄이 나뉘지 않는 글자일 때도 있다.
        givenPage("monetary20270127a1.htm", "<p>in a target range of 4-1/4 to 4&#8209;1/2 percent.</p>");

        collector.collect(FOMC);

        assertRate(FOMC, "4.5", "4.25");
        assertRate(release(MarketEventKind.FOMC, "2027-03-17"), null, "4.5");
    }

    @Test
    void 유럽은_그날_발표문의_예금금리를_읽고_동결도_받는다() {
        givenPage(
                "/mopo/2027/html/index_include",
                "<a href=\"/press/pr/date/2027/html/ecb.mp270204~0a1b.en.html\">Monetary policy decisions</a>");
        givenPage(
                "ecb.mp270204~0a1b.en.html",
                "the interest rates on the <b>deposit facility</b>, the main refinancing operations and the marginal"
                        + " lending facility will remain unchanged at 2.75%, 2.90% and 3.15% respectively.");

        collector.collect(ECB);

        assertRate(ECB, "2.75", "2.75");
    }

    @Test
    void 일본은_바꿨다는_발표인데_첫_화면이_옛_금리면_기다린다() {
        givenBojTitle("Change in the Guideline for Money Market Operations&nbsp;[PDF&nbsp;218KB]");
        givenBojHome("1.5");
        collector.collect(BOJ);
        assertRate(BOJ, null, "1.5");

        givenBojHome("1.75");
        collector.collect(BOJ);
        assertRate(BOJ, "1.75", "1.5");
    }

    @Test
    void 일본이_동결하면_같은_금리를_이번_금리로_받는다() {
        givenBojTitle("Statement on Monetary Policy&nbsp;");
        givenBojHome("1.5");

        collector.collect(BOJ);

        assertRate(BOJ, "1.5", "1.5");
    }

    @Test
    void 한국은_통계에서_결정일의_금리를_받는다() {
        when(bankOfKoreaClient.findBaseRate(BOK.date())).thenReturn(Optional.of(new BigDecimal("3.5")));

        collector.collect(BOK);

        assertRate(BOK, "3.5", "3.25");
    }

    @Test
    void 금리_문장을_못_찾으면_추측하지_않는다() {
        givenPage("monetary20270127a1.htm", "<p>The Committee decided.</p>");

        assertThatThrownBy(() -> collector.collect(FOMC)).isInstanceOf(BadRequestException.class);

        assertRate(FOMC, null, "4.25");
    }

    private void givenBojTitle(String title) {
        givenPage("state_2027", "<td><a href=\"/en/mopo/mpmdeci/mpr_2027/k270122a.pdf\">" + title + "</a></td>");
    }

    private void givenBojHome(String rate) {
        givenPage(
                "/en/index.htm",
                "encourage the uncollateralized overnight call rate to remain at around " + rate + " percent.");
    }

    private void givenPage(String urlPart, String html) {
        when(client.find(contains(urlPart))).thenReturn(Optional.of(html));
    }

    private void assertRate(MarketEvent event, String value, String previousValue) {
        MarketEvent filled = collector.addValues(event);
        if (value == null) {
            assertThat(filled.value()).isNull();
        } else {
            assertThat(filled.value()).isEqualByComparingTo(value);
        }
        assertThat(filled.previousValue()).isEqualByComparingTo(previousValue);
    }

    private static MarketEvent release(MarketEventKind kind, String date) {
        return MarketEvent.release(kind, LocalDate.parse(date));
    }
}
