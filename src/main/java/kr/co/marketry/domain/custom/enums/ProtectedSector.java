package kr.co.marketry.domain.custom.enums;

/**
 * 모든 사용자에게 항상 대분류로 존재하는 보호 업종. 삭제·이름 변경·이동·하위 업종 만들기가 불가능하고, 다른 업종이 같은 이름을 쓸 수도 없다.
 * 선언 순서가 화면의 표시 순서(맨 아래)다.
 */
public enum ProtectedSector {
    UNCLASSIFIED("미분류"), // 사용자가 직접 정리하는 칸. 한국은 거래가 재개된 종목이 옮겨 온다
    NEW_LISTING("신규 상장"), // 한국·대만 — 신규 상장 종목이 자동 배정된다
    NEW_INCLUSION("신규 편입"), // 일본·미국 — 지수에 새로 편입된 종목이 자동 배정된다(2026-12-06)
    SUSPENDED("거래 정지"); // 한국 — 거래 정지 종목이 자동 배정된다

    private final String sectorName;

    ProtectedSector(String sectorName) {
        this.sectorName = sectorName;
    }

    public String getSectorName() {
        return sectorName;
    }

    public static boolean isReservedName(String name) {
        return java.util.Arrays.stream(values()).anyMatch(sector -> sector.sectorName.equals(name));
    }
}
