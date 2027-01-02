package kr.co.marketry.domain.stock.collector;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import kr.co.marketry.domain.stock.client.BankOfKoreaClient;
import kr.co.marketry.domain.stock.client.PolicyRateClient;
import kr.co.marketry.domain.stock.dto.MarketEvent;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 금리 결정의 숫자(%). 기준 파일(policy-rates.csv)에서 시작해 발표문에서 읽은 금리를 더한다. 받은 값은 메모리에만 있어 서버가 다시 켜지면 가장
 * 최근 결정을 다시 받는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PolicyRateCollector {
    static final List<MarketEventKind> KINDS =
            List.of(MarketEventKind.FOMC, MarketEventKind.ECB, MarketEventKind.BOJ, MarketEventKind.BOK);
    private static final String FED_HOST = "https://www.federalreserve.gov";
    private static final String ECB_HOST = "https://www.ecb.europa.eu";
    private static final String BOJ_HOST = "https://www.boj.or.jp/en";
    private static final String BOJ_CHANGE_TITLE = "Change in the Guideline for Money Market Operations";

    private final PolicyRateClient client;
    private final BankOfKoreaClient bankOfKoreaClient;
    private final Map<MarketEventKind, NavigableMap<LocalDate, BigDecimal>> rates = readFile();

    /** 가장 최근 결정의 금리를 받는다. 발표문이 아직 없으면 아무것도 바꾸지 않는다. */
    public void collect(MarketEvent decision) {
        LocalDate date = decision.date();
        Optional<BigDecimal> rate =
                switch (decision.kind()) {
                    case FOMC ->
                        client.find(FED_HOST + "/newsevents/pressreleases/monetary"
                                        + date.format(DateTimeFormatter.BASIC_ISO_DATE) + "a1.htm")
                                .map(html -> PolicyRateParser.parse(MarketEventKind.FOMC, html));
                    case ECB ->
                        client.find(ECB_HOST + "/press/govcdec/mopo/" + date.getYear() + "/html/index_include.en.html")
                                .flatMap(html -> PolicyRateParser.findEcbStatementPath(html, date))
                                .flatMap(path -> client.find(ECB_HOST + path))
                                .map(html -> PolicyRateParser.parse(MarketEventKind.ECB, html));
                    case BOJ -> findBojRate(date);
                    case BOK -> bankOfKoreaClient.findBaseRate(date);
                    default ->
                        throw new IllegalArgumentException(decision.kind().getCode());
                };
        rate.ifPresent(value -> {
            rates.get(decision.kind()).put(date, value);
            log.info("[금리 숫자 수집 완료] | context : {}|{}|{}", decision.kind(), date, value);
        });
    }

    public MarketEvent addValues(MarketEvent event) {
        if (KINDS.contains(event.kind()) == false) {
            return event;
        }
        return event.withValue(rates.get(event.kind()).get(event.date()))
                .withPreviousValue(findPreviousRate(event.kind(), event.date()));
    }

    // 발표문이 PDF라 금리는 첫 화면에서 읽는다. 바꿨다는 제목인데 첫 화면이 옛 금리면 아직 고쳐지지 않은 것이라 다음에 다시 받는다.
    private Optional<BigDecimal> findBojRate(LocalDate date) {
        return client.find(BOJ_HOST + "/mopo/mpmdeci/state_" + date.getYear() + "/index.htm")
                .flatMap(html -> PolicyRateParser.findBojStatementTitle(html, date))
                .flatMap(title -> client.find(BOJ_HOST + "/index.htm")
                        .map(html -> PolicyRateParser.parse(MarketEventKind.BOJ, html))
                        .filter(rate -> title.startsWith(BOJ_CHANGE_TITLE) == false
                                || rate.compareTo(findPreviousRate(MarketEventKind.BOJ, date)) != 0));
    }

    private BigDecimal findPreviousRate(MarketEventKind kind, LocalDate date) {
        Map.Entry<LocalDate, BigDecimal> previous = rates.get(kind).lowerEntry(date);
        return previous == null ? null : previous.getValue();
    }

    private static Map<MarketEventKind, NavigableMap<LocalDate, BigDecimal>> readFile() {
        Map<MarketEventKind, NavigableMap<LocalDate, BigDecimal>> result = new ConcurrentHashMap<>();
        for (String line : ResourceLines.read("policy-rates.csv")) {
            String[] fields = line.split(",", -1);
            result.computeIfAbsent(MarketEventKind.codeOf(fields[0]), key -> new ConcurrentSkipListMap<>())
                    .put(LocalDate.parse(fields[1]), new BigDecimal(fields[2]));
        }
        return result;
    }
}
