package kr.co.marketry.domain.stock.collector;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import org.springframework.web.util.HtmlUtils;

/** 중앙은행 발표문에서 새 금리를 읽는다. 발표문의 문장이 바뀌면 추측하지 않고 예외를 던진다. */
final class PolicyRateParser {
    // 4 to 4-1/4 percent처럼 범위로 적힌다. 위쪽 금리를 쓴다.
    private static final Pattern FED_RATE = Pattern.compile("target range of \\S+ to (\\S+) percent");
    private static final Pattern FED_DASH = Pattern.compile("[-\u2011\u2013]");
    // 세 금리 가운데 맨 앞의 예금금리를 쓴다.
    private static final Pattern ECB_RATE =
            Pattern.compile("interest rates? on the deposit facility.*?(\\d+\\.\\d+)\\s?%");
    private static final Pattern BOJ_RATE =
            Pattern.compile("overnight call rate to remain at around (\\d+(?:\\.\\d+)?) percent");
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("yyMMdd");

    private PolicyRateParser() {}

    static BigDecimal parse(MarketEventKind kind, String html) {
        return switch (kind) {
            case FOMC -> parseFraction(find(FED_RATE, kind, html));
            case ECB -> new BigDecimal(find(ECB_RATE, kind, html));
            case BOJ -> new BigDecimal(find(BOJ_RATE, kind, html));
            default -> throw new IllegalArgumentException(kind.getCode());
        };
    }

    /** 그날 나온 발표문의 주소. 목록에 아직 없으면 비어 있다. */
    static Optional<String> findEcbStatementPath(String html, LocalDate date) {
        return findFirst(
                "(/press/pr/date/\\d{4}/html/ecb\\.mp" + date.format(SHORT_DATE) + "~[0-9a-f]+\\.en\\.html)", html);
    }

    /** 그날 나온 발표문의 제목. 목록에 아직 없으면 비어 있다. */
    static Optional<String> findBojStatementTitle(String html, LocalDate date) {
        return findFirst("/k" + date.format(SHORT_DATE) + "a\\.(?:pdf|htm)\"[^>]*>([^<]+)</a>", html);
    }

    private static Optional<String> findFirst(String pattern, String html) {
        return Pattern.compile(pattern)
                .matcher(html)
                .results()
                .map(result -> result.group(1))
                .findFirst();
    }

    private static String find(Pattern pattern, MarketEventKind kind, String html) {
        Matcher matcher = pattern.matcher(toText(html));
        if (matcher.find()) {
            return matcher.group(1);
        }
        throw new BadRequestException(ErrorCode.MARKET_EVENT_COLLECT_FAILED, kind, "금리 문장 없음");
    }

    // 3-3/4는 3.75다.
    private static BigDecimal parseFraction(String text) {
        BigDecimal sum = BigDecimal.ZERO;
        for (String part : FED_DASH.split(text, -1)) {
            String[] fraction = part.split("/", -1);
            BigDecimal number = new BigDecimal(fraction[0]);
            if (fraction.length == 2) {
                number = number.divide(new BigDecimal(fraction[1]), 3, RoundingMode.UNNECESSARY);
            }
            sum = sum.add(number);
        }
        return sum;
    }

    private static String toText(String html) {
        return HtmlUtils.htmlUnescape(html.replaceAll("<[^>]+>", " "))
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ");
    }
}
