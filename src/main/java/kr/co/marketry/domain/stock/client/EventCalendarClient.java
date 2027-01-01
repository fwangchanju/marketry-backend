package kr.co.marketry.domain.stock.client;

import java.nio.charset.StandardCharsets;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.stock.enums.MarketEventKind;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** 중앙은행과 미국 경제분석국(BEA)의 공개 일정 페이지를 받는다. 이용 조건은 출처를 적는 것이다(2027-01-02 확인). */
@Component
@RequiredArgsConstructor
public class EventCalendarClient {
    private static final String USER_AGENT = "Mozilla/5.0";

    private final RestClient restClient;

    public String fetch(MarketEventKind kind) {
        byte[] body = restClient
                .get()
                .uri(kind.getSourceUrl())
                .header("User-Agent", USER_AGENT)
                .retrieve()
                .body(byte[].class);
        if (body == null) {
            throw new BadRequestException(ErrorCode.MARKET_EVENT_COLLECT_FAILED, kind);
        }
        // 글자 종류를 적지 않는 곳이 있어 직접 푼다. 네 곳 모두 UTF-8이다.
        return new String(body, StandardCharsets.UTF_8);
    }
}
