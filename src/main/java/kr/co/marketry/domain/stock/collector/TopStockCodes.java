package kr.co.marketry.domain.stock.collector;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;

/** 화면에 보일 시가총액 상위 종목 코드 파일(한 줄에 하나)을 읽는다. 순위를 다시 매기면 파일을 바꿔 배포한다. */
final class TopStockCodes {
    private TopStockCodes() {}

    static Set<String> read(String resource) {
        try {
            return new ClassPathResource(resource)
                    .getContentAsString(StandardCharsets.UTF_8)
                    .lines()
                    .filter(line -> line.isBlank() == false)
                    .collect(Collectors.toUnmodifiableSet());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
