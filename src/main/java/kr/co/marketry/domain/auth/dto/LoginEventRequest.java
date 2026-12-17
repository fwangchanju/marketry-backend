package kr.co.marketry.domain.auth.dto;

/** 화면이 보내는 로그인 단계 하나. step은 OPEN·START·SUCCESS·CANCEL·FAIL, provider는 OPEN이면 없다. */
public record LoginEventRequest(String step, String provider) {}
