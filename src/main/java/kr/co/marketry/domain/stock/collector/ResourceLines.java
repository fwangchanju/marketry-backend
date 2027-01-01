package kr.co.marketry.domain.stock.collector;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.ClassPathResource;

/** 한 줄에 하나씩 적은 기준 파일(종목 코드, 휴장일, 일정)을 적힌 순서대로 읽는다. 내용이 바뀌면 파일을 고쳐 배포한다. */
final class ResourceLines {
    private ResourceLines() {}

    static List<String> read(String resource) {
        try {
            return new ClassPathResource(resource)
                    .getContentAsString(StandardCharsets.UTF_8)
                    .lines()
                    .filter(line -> line.isBlank() == false)
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
