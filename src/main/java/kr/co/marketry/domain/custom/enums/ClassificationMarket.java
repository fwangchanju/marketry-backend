package kr.co.marketry.domain.custom.enums;

import java.util.List;

/**
 * 회원 분류(업종·종목 배정·버전)가 속한 시장. 분류를 읽거나 지울 때는 항상 시장을 함께 넘긴다.
 * 분류 동작은 시장과 상관없이 같고, 시장마다 다른 규칙만 여기에 둔다.
 */
public enum ClassificationMarket {
    KOREA,
    JAPAN,
    USA,
    TAIWAN;

    // 대만 종목코드는 일본과 같은 숫자 네 자리라 겹치는 코드가 있는데(1605 등), 배정 표는 회원마다 종목코드 하나에 한 줄만 담는다.
    private static final String TAIWAN_STORED_SUFFIX = ".TW";

    private List<ProtectedSector> protectedSectors() {
        return switch (this) {
            case KOREA -> List.of(ProtectedSector.UNCLASSIFIED, ProtectedSector.NEW_LISTING, ProtectedSector.SUSPENDED);
            case JAPAN, USA -> List.of(ProtectedSector.UNCLASSIFIED, ProtectedSector.NEW_INCLUSION);
            case TAIWAN -> List.of(ProtectedSector.UNCLASSIFIED, ProtectedSector.NEW_LISTING);
        };
    }

    public List<String> protectedSectorNames() {
        return protectedSectors().stream().map(ProtectedSector::getSectorName).toList();
    }

    /** 새로 들어온 종목을 자동으로 넣는 업종. 전 종목을 다루는 한국·대만은 신규 상장, 지수 종목만 다루는 일본·미국은 신규 편입이다. */
    public String newStockSectorName() {
        return switch (this) {
            case KOREA, TAIWAN -> ProtectedSector.NEW_LISTING.getSectorName();
            case JAPAN, USA -> ProtectedSector.NEW_INCLUSION.getSectorName();
        };
    }

    /**
     * 업종 이름으로 쓸 수 없는 이름. 시장마다 있는 보호 업종이 다르지만, 화면이 이 이름들을 특별 업종으로 다루므로
     * 어느 시장에서도 보호 업종 이름은 새 업종 이름으로 쓰지 못한다.
     */
    public boolean isReservedName(String name) {
        return ProtectedSector.isReservedName(name);
    }

    /** 처음부터 주어지는 업종(삭제·이름 변경·이동 불가)인지. */
    public boolean isProtectedName(String name) {
        return protectedSectorNames().contains(name);
    }

    /** 거래 정지 종목을 거래 정지 업종에 자동으로 넣고 잠그는 시장인지. */
    public boolean locksSuspendedStocks() {
        return this == KOREA;
    }

    /** 배정 표에 적는 종목코드. 대만만 코드 뒤에 나라 표시를 붙여 일본 코드와 겹치지 않게 한다. */
    public String toStoredStockCode(String stockCode) {
        return this == TAIWAN ? stockCode + TAIWAN_STORED_SUFFIX : stockCode;
    }

    /** 배정 표의 종목코드를 화면과 시세가 쓰는 코드로 되돌린다. */
    public String fromStoredStockCode(String storedStockCode) {
        return this == TAIWAN && storedStockCode.endsWith(TAIWAN_STORED_SUFFIX)
                ? storedStockCode.substring(0, storedStockCode.length() - TAIWAN_STORED_SUFFIX.length())
                : storedStockCode;
    }

    /** 버전에 약칭·색상·시가총액 구간·화면 설정까지 담는 시장인지. 아니면 업종과 종목 배정만 담고 되돌린다. */
    public boolean keepsSettingsInSnapshot() {
        return this == KOREA;
    }
}
