package kr.co.marketry.domain.auth.dto;

/** 한 시각(KST, 0~23시)에 그날 처음 들어온 비회원 방문자 수(연인원, 하루에 한 번씩 센 합). */
public record AdminVisitorHourResponse(Integer hour, long visitors) {}
