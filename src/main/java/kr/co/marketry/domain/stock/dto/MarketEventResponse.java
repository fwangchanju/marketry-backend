package kr.co.marketry.domain.stock.dto;

import java.time.OffsetDateTime;
import java.util.List;
import kr.co.marketry.domain.stock.enums.MarketEventKind;

public record MarketEventResponse(List<KindStatus> kinds, List<MarketEvent> events) {

    /**
     * 종류별 자료 상태.
     *
     * @param available 줄 자료가 있는가. 출처를 다시 받지 못해도 마지막으로 받은 자료가 있으면 참이다
     * @param lastSuccessAt 출처에서 마지막으로 받은 한국 시각. 서버가 켜진 뒤 아직 못 받았거나 받지 않는 종류면 null
     */
    public record KindStatus(MarketEventKind kind, boolean available, OffsetDateTime lastSuccessAt) {}
}
