package kr.co.marketry.domain.auth.dto;

import kr.co.marketry.domain.auth.enums.VisitorDevice;

/** 한 화면 종류(PC·MOBILE)로 본 비회원 방문자 수(연인원, 하루에 한 번씩 센 합). */
public record AdminVisitorDeviceResponse(VisitorDevice device, long visitors) {}
