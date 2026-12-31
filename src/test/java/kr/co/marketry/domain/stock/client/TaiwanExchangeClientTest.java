package kr.co.marketry.domain.stock.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.DayPrice;
import kr.co.marketry.domain.stock.client.TaiwanExchangeClient.PriceEvent;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

class TaiwanExchangeClientTest {
    private static final LocalDate DAY = LocalDate.of(2024, 6, 21);

    @Test
    void 응답이_없으면_세_번까지_다시_부른다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        var url = requestTo(containsString("/MI_INDEX"));
        server.expect(ExpectedCount.twice(), url).andRespond(withException(new IOException("Request cancelled")));
        server.expect(url).andRespond(withSuccess("{\"stat\":\"No Data!\"}", MediaType.APPLICATION_JSON));

        assertThat(client(builder).fetchDayPrices(DAY)).isEmpty();
        server.verify();
    }

    @Test
    void 세_번_모두_응답이_없으면_실패한다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(ExpectedCount.times(3), requestTo(containsString("/MI_INDEX")))
                .andRespond(withException(new IOException("Request cancelled")));

        assertThatThrownBy(() -> client(builder).fetchDayPrices(DAY)).isInstanceOf(ResourceAccessException.class);
        server.verify();
    }

    private static TaiwanExchangeClient client(RestClient.Builder builder) {
        return new TaiwanExchangeClient(
                builder.build(), new ObjectMapper(), "https://twse.test", "https://tpex.test", Duration.ZERO);
    }

    @Test
    void 거래소_표에_빠진_감자는_그_기간에만_더한다() {
        LocalDate day = LocalDate.of(2024, 11, 19);

        assertThat(TaiwanExchangeClient.missingEvents(day, day))
                .extracting(TaiwanExchangeClient.PriceEvent::stockCode)
                .containsExactly("8101");
        assertThat(TaiwanExchangeClient.missingEvents(day.plusDays(1), day.plusMonths(1)))
                .isEmpty();
    }

    @Test
    void 상장_시세에서_기준가를_계산하고_배당락과_거래_없음을_구분한다() throws Exception {
        JsonNode response = json("""
                {"stat":"OK","date":"20240621","tables":[{},{"fields":["Index","Closing Index"],"data":[["a","1"]]},
                {"fields":["Security Code","Trade Volume","Opening Price","Highest Price","Lowest Price","Closing Price","Dir(+/-)","Change"],
                "data":[["0050","1","1","1","1","1","+","0"],
                ["2330","1,200","980.00","1,000.00","970.00","990.00","<p style= color:green>-</p>","10.00"],
                ["2548","5","163.50","164.00","153.00","153.00","X","0.00"],
                ["1435","163","--","--","--","--"," ","0.00"]]}]}""");

        Map<String, DayPrice> prices = TaiwanExchangeClient.parseTwseDay(response, DAY);

        assertThat(prices).containsOnlyKeys("2330", "2548", "1435");
        assertThat(prices.get("2330").base()).isEqualByComparingTo("1000");
        assertThat(prices.get("2330").volume()).isEqualTo(1200);
        assertThat(prices.get("2548").base()).isNull();
        assertThat(prices.get("1435").traded()).isFalse();
    }

    @Test
    void 다른_날의_상장_시세는_쓰지_않는다() throws Exception {
        assertThat(TaiwanExchangeClient.parseTwseDay(json("{\"stat\":\"No Data!\"}"), DAY))
                .isEmpty();
    }

    @Test
    void 장외_시세는_칸_이름의_빈칸을_무시하고_읽는다() throws Exception {
        JsonNode response = json("""
                {"stat":"ok","tables":[{"date":"113/06/21","fields":["代號","名稱","收盤 ","漲跌","開盤 ","最高 ","最低","成交股數  "],
                "data":[["6266","a","32.50","-0.05","32.60","32.70","32.30","384,000"],
                ["1259","b","----","---","----","----","----","0"],
                ["5904","c","500.00","除權息","500","500","500","10"]]}]}""");

        Map<String, DayPrice> prices = TaiwanExchangeClient.parseTpexDay(response, DAY);

        assertThat(prices.get("6266").base()).isEqualByComparingTo("32.55");
        assertThat(prices.get("1259").traded()).isFalse();
        assertThat(prices.get("5904").base()).isNull();
        assertThat(TaiwanExchangeClient.parseTpexDay(response, DAY.plusDays(1))).isEmpty();
    }

    @Test
    void 현금배당은_앞_가격을_바꾸지_않고_주식배당은_그_몫만_반영한다() {
        assertThat(exRight("165.00", "160.50", "160.70", "0", true).factor()).isEqualByComparingTo("1");
        // 현금 7.5 + 주식 10% → 현금을 뺀 182에서 165.45
        assertThat(exRight("189.50", "165.50", "165.45", "7.5", false).factor()).isEqualByComparingTo("0.9090659341");
        // 유상증자만 있으면 기준가가 전날 종가와 같다.
        assertThat(exRight("32.00", "32.00", "32.00", "0", false).factor()).isEqualByComparingTo("1");
    }

    @Test
    void 현금배당_숫자를_모르면_비율을_비워_둔다() {
        PriceEvent event = TaiwanExchangeClient.toExRightEvent(
                DAY, "2330", new BigDecimal("189.50"), new BigDecimal("165.50"), new BigDecimal("165.45"), null, false);

        assertThat(event.hasFactor()).isFalse();
        assertThat(event.base()).isEqualByComparingTo("165.50");
    }

    @Test
    void 장외_배당락과_감자를_읽는다() throws Exception {
        List<PriceEvent> events = new ArrayList<>();
        TaiwanExchangeClient.parseTpexExRights(events, json("""
                {"stat":"ok","tables":[{"fields":["除權息日期","代號","除權息前收盤價","權/息","開始交易基準價","減除股利參考價","現金股利"],
                "data":[["113/06/21","5904","526.00","除權息","500.00","500.00","21.00000000"],
                ["109/12/21","00853B","38.22","除息","37.97","37.97","0.25"]]}]}"""));
        TaiwanExchangeClient.addResumptions(events, json("""
                {"stat":"ok","tables":[{"fields":["恢復買賣日期","股票代號","最後交易日之收盤價格","減資恢復買賣開始日參考價格","開始交易基準價"],
                "data":[["1131007","3171","26.50","43.00","43.00"]]}]}"""), "最後交易日之收盤價格", "減資恢復買賣開始日參考價格");
        TaiwanExchangeClient.addResumptions(events, json("{\"stat\":\"很抱歉，沒有符合條件的資料!\"}"), "停止買賣前收盤價格", "恢復買賣參考價");

        assertThat(events)
                .containsExactly(
                        new PriceEvent(DAY, "5904", new BigDecimal("500.00"), new BigDecimal("0.9900990099")),
                        new PriceEvent(
                                LocalDate.of(2024, 10, 7),
                                "3171",
                                new BigDecimal("43.00"),
                                new BigDecimal("1.6226415094")));
    }

    @Test
    void 응답이_이상하면_예외를_던진다() throws Exception {
        JsonNode response = json("{\"stat\":\"error\"}");

        assertThatThrownBy(() -> TaiwanExchangeClient.rows(response)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 연호_날짜와_현금배당_문구를_읽는다() {
        assertThat(TaiwanExchangeClient.minguoDate("113年06月21日")).isEqualTo(DAY);
        assertThat(TaiwanExchangeClient.minguoDate("1130621")).isEqualTo(DAY);
        assertThat(TaiwanExchangeClient.minguoDate("")).isNull();
        assertThat(TaiwanExchangeClient.parseCashDividend("7.5 元／股")).isEqualByComparingTo("7.5");
        assertThat(TaiwanExchangeClient.parseCashDividend("0 元／股")).isEqualByComparingTo("0");
        assertThat(TaiwanExchangeClient.parseCashDividend("")).isNull();
    }

    private static PriceEvent exRight(String previous, String base, String reference, String cash, boolean cashOnly) {
        return TaiwanExchangeClient.toExRightEvent(
                DAY,
                "2330",
                new BigDecimal(previous),
                new BigDecimal(base),
                new BigDecimal(reference),
                new BigDecimal(cash),
                cashOnly);
    }

    private static JsonNode json(String text) throws Exception {
        return new ObjectMapper().readTree(text);
    }
}
