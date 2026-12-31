package kr.co.marketry.domain.stock.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.chrono.MinguoDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * 대만 증권거래소(상장)와 타이베이거래소(장외)의 공개 자료를 받는다. 하루치 전 종목 시세, 가권지수, 기준가가 바뀌는 날(배당락·권리락·감자·액면변경)을
 * 준다. 짧은 간격으로 여러 번 부르면 막히므로 호출마다 쉰다.
 *
 * <p>응답이 비정상이면 예외를 던져 호출부가 그날을 저장하지 않고 다음에 다시 받게 한다.
 */
@Slf4j
@Component
public class TaiwanExchangeClient {
    private static final String USER_AGENT = "Mozilla/5.0";
    private static final String NO_ROWS = "沒有符合條件";
    private static final DateTimeFormatter COMPACT = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter SLASH = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final Pattern STOCK_CODE = Pattern.compile("[1-9]\\d{3}");
    private static final Pattern NUMBER = Pattern.compile("[+-]?\\d+(\\.\\d+)?");
    private static final Pattern DATE_PARTS = Pattern.compile("(\\d{3})\\D?(\\d{2})\\D?(\\d{2})\\D?");
    private static final String CASH_ONLY_TWSE = "息";
    private static final String CASH_AND_STOCK_TWSE = "權息";
    private static final String CASH_ONLY_TPEX = "除息";
    private static final int FACTOR_SCALE = 10;
    private static final int MAX_ATTEMPTS = 3;
    // 거래소 감자 표에 빠져 있는 건. 8101은 5주를 1주로 합치고 거래를 다시 열었다.
    private static final List<PriceEvent> MISSING_EVENTS =
            List.of(new PriceEvent(LocalDate.of(2024, 11, 19), "8101", new BigDecimal("9.50"), BigDecimal.valueOf(5)));

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String twseUrl;
    private final String tpexUrl;
    private final Duration callInterval;

    public TaiwanExchangeClient(
            @Qualifier("taiwanRestClient") RestClient restClient,
            ObjectMapper objectMapper,
            @Value("${taiwan-quote.twse-url:https://www.twse.com.tw}") String twseUrl,
            @Value("${taiwan-quote.tpex-url:https://www.tpex.org.tw}") String tpexUrl,
            @Value("${taiwan-quote.call-interval:3s}") Duration callInterval) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.twseUrl = twseUrl;
        this.tpexUrl = tpexUrl;
        this.callInterval = callInterval;
    }

    /** 그 달의 거래일별 가권지수. 날짜 순서다. 아직 마감하지 않은 날과 휴장일은 없다. */
    public List<IndexBar> fetchIndexBars(YearMonth month) {
        String date = month.atDay(1).format(COMPACT);
        Map<LocalDate, Long> volumes = new HashMap<>();
        for (Row row : rows(fetch(twseUrl + "/rwd/en/afterTrading/FMTQIK?response=json&date=" + date))) {
            volumes.put(
                    LocalDate.parse(row.text("Date"), SLASH),
                    row.number("Trade Volume").longValue());
        }
        return parseIndexBars(fetch(twseUrl + "/rwd/en/TAIEX/MI_5MINS_HIST?response=json&date=" + date), volumes);
    }

    static List<IndexBar> parseIndexBars(JsonNode response, Map<LocalDate, Long> volumes) {
        return rows(response).stream()
                .map(row -> {
                    LocalDate date = LocalDate.parse(row.text("Date"), SLASH);
                    return new IndexBar(
                            date,
                            row.number("Opening Index"),
                            row.number("Highest Index"),
                            row.number("Lowest Index"),
                            row.number("Closing Index"),
                            volumes.getOrDefault(date, 0L));
                })
                .toList();
    }

    /** 상장·장외 전 종목의 그날 시세. 두 거래소 중 한 곳이라도 아직 없으면 빈 결과다. */
    public Map<String, DayPrice> fetchDayPrices(LocalDate date) {
        Map<String, DayPrice> prices = parseTwseDay(
                fetch(twseUrl + "/rwd/en/afterTrading/MI_INDEX?type=ALLBUT0999&response=json&date="
                        + date.format(COMPACT)),
                date);
        if (prices.isEmpty()) {
            return Map.of();
        }
        Map<String, DayPrice> tpex = parseTpexDay(
                fetch(tpexUrl + "/www/zh-tw/afterTrading/otc?type=EW&response=json&date=" + date.format(SLASH)), date);
        if (tpex.isEmpty()) {
            return Map.of();
        }
        prices.putAll(tpex);
        return prices;
    }

    static Map<String, DayPrice> parseTwseDay(JsonNode response, LocalDate date) {
        Map<String, DayPrice> prices = new HashMap<>();
        if (date.format(COMPACT).equals(response.path("date").asText()) == false) {
            return prices;
        }
        for (Row row : rows(response, "Closing Price")) {
            String code = row.text("Security Code");
            if (STOCK_CODE.matcher(code).matches() == false) {
                continue;
            }
            prices.put(
                    code,
                    dayPrice(
                            row.number("Opening Price"),
                            row.number("Highest Price"),
                            row.number("Lowest Price"),
                            row.number("Closing Price"),
                            signedChange(row.text("Dir(+/-)"), row.number("Change")),
                            row.number("Trade Volume")));
        }
        return prices;
    }

    // 방향 칸이 X면 전날과 비교하지 않는 날(배당락 등)이라 변동폭을 모른다.
    private static BigDecimal signedChange(String direction, BigDecimal change) {
        String sign = direction.replaceAll("<[^>]*>", "").strip();
        if (change == null || sign.equals("X")) {
            return null;
        }
        return sign.equals("-") ? change.negate() : change;
    }

    static Map<String, DayPrice> parseTpexDay(JsonNode response, LocalDate date) {
        Map<String, DayPrice> prices = new HashMap<>();
        JsonNode table = response.path("tables").path(0);
        if (date.equals(minguoDate(table.path("date").asText())) == false) {
            return prices;
        }
        for (Row row : rows(response)) {
            String code = row.text("代號");
            if (STOCK_CODE.matcher(code).matches() == false) {
                continue;
            }
            prices.put(
                    code,
                    dayPrice(
                            row.number("開盤"),
                            row.number("最高"),
                            row.number("最低"),
                            row.number("收盤"),
                            row.number("漲跌"),
                            row.number("成交股數")));
        }
        return prices;
    }

    private static DayPrice dayPrice(
            BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, BigDecimal change, BigDecimal volume) {
        if (close == null || close.signum() <= 0) {
            return DayPrice.NOT_TRADED;
        }
        return new DayPrice(
                open == null ? close : open,
                high == null ? close : high,
                low == null ? close : low,
                close,
                change == null ? null : close.subtract(change),
                volume == null ? 0 : volume.longValue());
    }

    /** 그 기간에 기준가가 바뀐 종목. */
    public List<PriceEvent> fetchPriceEvents(LocalDate from, LocalDate to) {
        List<PriceEvent> events = new ArrayList<>();
        String twseRange = "response=json&startDate=" + from.format(COMPACT) + "&endDate=" + to.format(COMPACT);
        String tpexRange = "response=json&startDate=" + from.format(SLASH) + "&endDate=" + to.format(SLASH);
        for (Row row : rows(fetch(twseUrl + "/rwd/zh/exRight/TWT49U?" + twseRange))) {
            addTwseExRight(events, row);
        }
        addResumptions(events, fetch(twseUrl + "/rwd/zh/reducation/TWTAUU?" + twseRange), "停止買賣前收盤價格", "恢復買賣參考價");
        addResumptions(events, fetch(twseUrl + "/rwd/zh/change/TWTB8U?" + twseRange), "停止買賣前收盤價格", "恢復買賣參考價");
        parseTpexExRights(events, fetch(tpexUrl + "/www/zh-tw/bulletin/exDailyQ?" + tpexRange));
        addResumptions(
                events, fetch(tpexUrl + "/www/zh-tw/bulletin/revivt?" + tpexRange), "最後交易日之收盤價格", "減資恢復買賣開始日參考價格");
        addResumptions(
                events, fetch(tpexUrl + "/www/zh-tw/bulletin/pvChgRslt?" + tpexRange), "最後交易日之收盤價格", "恢復買賣開始參考價");
        events.addAll(missingEvents(from, to));
        return events;
    }

    static List<PriceEvent> missingEvents(LocalDate from, LocalDate to) {
        return MISSING_EVENTS.stream()
                .filter(event ->
                        event.date().isBefore(from) == false && event.date().isAfter(to) == false)
                .toList();
    }

    private void addTwseExRight(List<PriceEvent> events, Row row) {
        String code = row.text("股票代號");
        if (STOCK_CODE.matcher(code).matches() == false) {
            return;
        }
        LocalDate date = minguoDate(row.text("資料日期"));
        String kind = row.text("權/息");
        // 현금배당과 주식배당이 겹친 날은 목록에 합계만 있어 현금 몫을 따로 받는다.
        BigDecimal cash = kind.equals(CASH_AND_STOCK_TWSE) ? fetchTwseCashDividend(code, date) : BigDecimal.ZERO;
        events.add(toExRightEvent(
                date,
                code,
                row.number("除權息前收盤價"),
                row.number("開盤競價基準"),
                row.number("減除股利參考價"),
                cash,
                kind.equals(CASH_ONLY_TWSE)));
    }

    private BigDecimal fetchTwseCashDividend(String code, LocalDate date) {
        List<Row> rows = rows(fetch(
                twseUrl + "/rwd/zh/exRight/TWT49UDetail?response=json&STK_NO=" + code + "&T1=" + date.format(COMPACT)));
        if (rows.isEmpty()) {
            throw new IllegalStateException("대만 배당락 상세가 없습니다: " + code + " " + date);
        }
        return parseCashDividend(rows.getFirst().text("(每股配發現金股利)除息"));
    }

    /** 숫자를 찾지 못하면 null. 0으로 보면 앞 가격을 틀린 비율로 고치게 된다. */
    static BigDecimal parseCashDividend(String text) {
        Matcher matcher = NUMBER.matcher(text.replace(",", ""));
        return matcher.find() ? new BigDecimal(matcher.group()) : null;
    }

    static void parseTpexExRights(List<PriceEvent> events, JsonNode response) {
        for (Row row : rows(response)) {
            String code = row.text("代號");
            if (STOCK_CODE.matcher(code).matches() == false) {
                continue;
            }
            events.add(toExRightEvent(
                    minguoDate(row.text("除權息日期")),
                    code,
                    row.number("除權息前收盤價"),
                    row.number("開始交易基準價"),
                    row.number("減除股利參考價"),
                    row.number("現金股利"),
                    row.text("權/息").equals(CASH_ONLY_TPEX)));
        }
    }

    /**
     * 과거 가격은 주식배당(무상증자 격)만 반영하고 현금배당은 반영하지 않는다(한국 수정주가와 같은 방식). 유상증자는 거래소도 기준가를 낮추지 않아 비율이
     * 1이 된다. 현금 몫을 모르면 비율도 비워 둔다.
     */
    static PriceEvent toExRightEvent(
            LocalDate date,
            String code,
            BigDecimal previousClose,
            BigDecimal basePrice,
            BigDecimal dividendReference,
            BigDecimal cash,
            boolean cashOnly) {
        BigDecimal factor = BigDecimal.ONE;
        if (cashOnly == false) {
            if (cash == null) {
                return new PriceEvent(date, code, basePrice, null);
            }
            BigDecimal withoutCash = previousClose.subtract(cash);
            if (withoutCash.signum() <= 0) {
                throw new IllegalStateException("대만 배당락 값이 이상합니다: " + code + " " + date);
            }
            BigDecimal ratio = dividendReference.divide(withoutCash, FACTOR_SCALE, RoundingMode.HALF_UP);
            // 반올림 때문에 1을 조금 넘거나 1에 아주 가까운 값은 바뀌지 않은 것이다.
            factor = ratio.compareTo(new BigDecimal("0.999")) >= 0 ? BigDecimal.ONE : ratio;
        }
        return new PriceEvent(date, code, basePrice, factor);
    }

    static void addResumptions(
            List<PriceEvent> events, JsonNode response, String previousColumn, String referenceColumn) {
        for (Row row : rows(response)) {
            String code = row.hasColumn("股票代號") ? row.text("股票代號") : row.text("證券代號");
            if (STOCK_CODE.matcher(code).matches() == false) {
                continue;
            }
            BigDecimal base = row.hasColumn("開盤競價基準") ? row.number("開盤競價基準") : row.number("開始交易基準價");
            events.add(new PriceEvent(
                    minguoDate(row.text("恢復買賣日期")),
                    code,
                    base,
                    row.number(referenceColumn)
                            .divide(row.number(previousColumn), FACTOR_SCALE, RoundingMode.HALF_UP)));
        }
    }

    /** 대만 연호 날짜(113/06/21, 1130621, 113年06月21日). 형식이 다르면 null. */
    static LocalDate minguoDate(String text) {
        Matcher matcher = DATE_PARTS.matcher(text.strip());
        if (matcher.matches() == false) {
            return null;
        }
        return LocalDate.from(MinguoDate.of(
                Integer.parseInt(matcher.group(1)),
                Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3))));
    }

    static List<Row> rows(JsonNode response) {
        return rows(response, null);
    }

    /** 응답에서 표의 줄을 꺼낸다. column이 있으면 그 칸이 있는 표를 고른다. 자료가 없다는 답은 빈 목록이고, 그 밖의 이상한 답은 예외다. */
    private static List<Row> rows(JsonNode response, String column) {
        String stat = response.path("stat").asText();
        if (stat.equalsIgnoreCase("ok") == false) {
            if (stat.contains(NO_ROWS)) {
                return List.of();
            }
            throw new IllegalStateException("대만 거래소 응답이 이상합니다: " + stat);
        }
        Iterable<JsonNode> tables = response.has("tables") ? response.path("tables") : List.of(response);
        for (JsonNode table : tables) {
            Map<String, Integer> columns = new HashMap<>();
            for (JsonNode field : table.path("fields")) {
                columns.put(field.asText().strip(), columns.size());
            }
            if (column != null && columns.containsKey(column) == false) {
                continue;
            }
            List<Row> rows = new ArrayList<>();
            table.path("data").forEach(data -> rows.add(new Row(columns, data)));
            return rows;
        }
        throw new IllegalStateException("대만 거래소 응답에 표가 없습니다");
    }

    /** 응답이 늦거나 연결이 끊기면 잠시 쉬고 다시 부른다. */
    private JsonNode fetch(String url) {
        for (int attempt = 1; ; attempt++) {
            try {
                return fetchOnce(url);
            } catch (ResourceAccessException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
                log.warn("[대만 거래소] 응답 없음, 다시 부름 | context : {}|{}", attempt, e.getMessage());
            }
        }
    }

    private JsonNode fetchOnce(String url) {
        try {
            Thread.sleep(callInterval);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("중단됨", e);
        }
        byte[] body = restClient
                .get()
                .uri(url)
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .retrieve()
                .body(byte[].class);
        try {
            return objectMapper.readTree(new String(body, java.nio.charset.StandardCharsets.UTF_8));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("대만 거래소 응답을 읽지 못했습니다", e);
        }
    }

    /** 표의 한 줄. 칸은 이름으로 찾고, 없는 칸이면 예외다. */
    record Row(Map<String, Integer> columns, JsonNode data) {
        boolean hasColumn(String column) {
            return columns.containsKey(column);
        }

        String text(String column) {
            Integer index = columns.get(column);
            if (index == null) {
                throw new IllegalStateException("대만 거래소 표에 칸이 없습니다: " + column + " " + new TreeMap<>(columns).keySet());
            }
            return data.path(index).asText().strip();
        }

        /** 숫자가 아니면(거래 없음 등) null. */
        BigDecimal number(String column) {
            String value = text(column).replace(",", "");
            return NUMBER.matcher(value).matches() ? new BigDecimal(value) : null;
        }
    }

    public record IndexBar(
            LocalDate date, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, long volume) {}

    /** 하루 시세. base는 등락률의 기준이 되는 값이고 거래소가 알려 주지 않으면 null이다. 거래가 없던 종목은 close가 null이다. */
    public record DayPrice(
            BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, BigDecimal base, long volume) {
        public static final DayPrice NOT_TRADED = new DayPrice(null, null, null, null, null, 0);

        public boolean traded() {
            return close != null;
        }
    }

    /** 기준가가 바뀐 날. base는 그날 등락률의 기준가, factor는 그 앞 가격에 곱할 비율이다(1이면 앞 가격을 바꾸지 않는다). */
    public record PriceEvent(LocalDate date, String stockCode, BigDecimal base, BigDecimal factor) {
        /** 거래소가 기준가를 숫자로 주지 않으면 false다. 그날 등락률을 구할 수 없다. */
        public boolean hasBase() {
            return base != null && base.signum() > 0;
        }

        /** 배당 숫자를 읽지 못해 앞 가격에 곱할 비율을 모르면 false다. */
        public boolean hasFactor() {
            return factor != null;
        }
    }
}
