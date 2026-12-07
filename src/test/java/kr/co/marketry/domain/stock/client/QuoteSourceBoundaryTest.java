package kr.co.marketry.domain.stock.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 시세 출처의 이름과 표기는 그 출처의 연결 코드에만 둔다. 수집기·서비스가 출처를 직접 부르거나 출처 표기를 쓰면 출처를 바꿀 때 그곳도 고쳐야
 * 하므로 막는다. 주석의 설명은 보지 않는다.
 */
class QuoteSourceBoundaryTest {
    private static final Path MAIN = Path.of("src/main/java");
    private static final Path STOCK = MAIN.resolve("kr/co/marketry/domain/stock");
    private static final List<Path> YAHOO_FILES = List.of(STOCK.resolve("client/YahooFinanceQuoteClient.java"));
    private static final Pattern YAHOO_REFERENCE = Pattern.compile("\\bYahoo\\w*");
    // 야후 표기: 도쿄 종목 접미사, 지수 기호, 환율 기호.
    private static final Pattern YAHOO_NOTATION = Pattern.compile("\"\\.T\"|\"\\^\\w+\"|=X\"");

    @Test
    void 야후_연결_코드는_그_파일과_야후_응답_타입에서만_쓴다() throws IOException {
        assertThat(violations(YAHOO_REFERENCE)).isEmpty();
    }

    @Test
    void 야후_종목_표기는_연결_코드_밖에_쓰지_않는다() throws IOException {
        assertThat(violations(YAHOO_NOTATION)).isEmpty();
    }

    private static List<String> violations(Pattern pattern) throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(MAIN)) {
            for (Path file :
                    paths.filter(path -> path.toString().endsWith(".java")).toList()) {
                if (YAHOO_FILES.contains(file) || isYahooResponse(file)) {
                    continue;
                }
                List<String> lines = Files.readAllLines(file);
                for (int index = 0; index < lines.size(); index++) {
                    String code = withoutComment(lines.get(index));
                    if (pattern.matcher(code).find()) {
                        found.add(file + ":" + (index + 1) + " " + code.strip());
                    }
                }
            }
        }
        return found;
    }

    private static boolean isYahooResponse(Path file) {
        return file.getParent().equals(STOCK.resolve("dto"))
                && file.getFileName().toString().startsWith("Yahoo");
    }

    private static String withoutComment(String line) {
        String trimmed = line.strip();
        if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
            return "";
        }
        int comment = line.indexOf("//");
        return comment < 0 ? line : line.substring(0, comment);
    }
}
