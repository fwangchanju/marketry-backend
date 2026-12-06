package kr.co.marketry.domain.custom.repository;

import java.time.LocalDateTime;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;

public interface CustomSectorRepositoryCustom {

    /** 해당 사용자가 업종을 만든 뒤 고친(이름·위치·제외 변경 등) 가장 최근 시각. 만들기만 하고 고친 적 없는 업종은 뺀다 —
     * 새 업종·신규 상장 업종을 서버가 모든 사용자에게 자동으로 만들 때(생성 시각 = 수정 시각)가 사용자가 고친 것으로 보이지 않게 하려는 것이다.
     * 고친 업종이 하나도 없으면 null. */
    LocalDateTime findLatestEditedAt(Long userId, ClassificationMarket market);

    /**
     * 지우는 변경(업종 삭제, 종목을 분류에서 빼기)도 "마지막 수정 시각"에 들어가게 그 시장의 미분류 업종 수정 시각을 지금으로 올린다.
     * 지운 행은 시각을 남기지 못하고, 보호 업종인 미분류는 늘 있어 사라지지 않는다(2026-12-06 사용자 결정). 미분류가 없으면 아무것도 바꾸지 않는다.
     */
    void markEdited(Long userId, ClassificationMarket market);
}
