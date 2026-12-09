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
 * 키움 이름은 키움 연결 코드와 키움 요청·응답 타입, 키움 오류 정의에만 둔다. 수집기·서비스가 키움을 직접 부르면 한국 출처를 바꿀 때 그곳도 고쳐야
 * 하므로 막는다. 주석의 설명은 보지 않는다.
 *
 * <p>STEP_TWO 파일은 출처 분리 2단계(종목 목록·일봉·과거 자료 받기)에서 옮길 곳이라 그때까지만 둔다. 옮기면 목록에서 지운다.
 */
class KoreaQuoteSourceBoundaryTest {
    private static final Path MAIN = Path.of("src/main/java");
    private static final Path ROOT = MAIN.resolve("kr/co/marketry");
    private static final Path STOCK = ROOT.resolve("domain/stock");
    private static final Pattern KIWOOM_REFERENCE = Pattern.compile("\\bKiwoom\\w*|\\bKIWOOM_\\w*");
    private static final List<Path> KIWOOM_FILES = List.of(
            ROOT.resolve("common/exception/ErrorCode.java"),
            ROOT.resolve("common/exception/BusinessException.java"),
            ROOT.resolve("config/ApplicationConfig.java"),
            STOCK.resolve("util/KiwoomValueParser.java"),
            STOCK.resolve("properties/KiwoomProperties.java"));
    private static final List<Path> STEP_TWO = List.of(
            STOCK.resolve("client/StockDailyPriceClient.java"),
            STOCK.resolve("collector/StockInfoCollector.java"),
            STOCK.resolve("service/HistoryBackfillService.java"));

    @Test
    void 키움_이름은_키움_연결_코드_밖에_쓰지_않는다() throws IOException {
        assertThat(violations()).isEmpty();
    }

    @Test
    void 지도_시세_수집기는_키움을_모른다() throws IOException {
        Path collector = STOCK.resolve("collector/MarketSnapshotCollector.java");
        assertThat(Files.readString(collector)).doesNotContain("Kiwoom", "KIWOOM_", "\"ka2");
    }

    private static List<String> violations() throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(MAIN)) {
            for (Path file :
                    paths.filter(path -> path.toString().endsWith(".java")).toList()) {
                if (isKiwoomSide(file)) {
                    continue;
                }
                List<String> lines = Files.readAllLines(file);
                for (int index = 0; index < lines.size(); index++) {
                    String code = withoutComment(lines.get(index));
                    if (KIWOOM_REFERENCE.matcher(code).find()) {
                        found.add(file + ":" + (index + 1) + " " + code.strip());
                    }
                }
            }
        }
        return found;
    }

    private static boolean isKiwoomSide(Path file) {
        String name = file.getFileName().toString();
        return KIWOOM_FILES.contains(file)
                || STEP_TWO.contains(file)
                || file.getParent().equals(STOCK.resolve("dto"))
                || (file.getParent().equals(STOCK.resolve("client")) && name.startsWith("Kiwoom"))
                || (file.getParent().equals(STOCK.resolve("exception")) && name.startsWith("Kiwoom"));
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
