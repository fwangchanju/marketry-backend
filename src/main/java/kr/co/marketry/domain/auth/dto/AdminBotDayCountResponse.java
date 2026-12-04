package kr.co.marketry.domain.auth.dto;

import java.time.LocalDate;

/** 하루의 로봇·자동 접속 횟수(모든 이름 합)와 그중 화면 없는 브라우저(headless) 횟수. 통계 화면이 막대를 둘로 쌓는다(2026-12-04). */
public record AdminBotDayCountResponse(LocalDate date, long visits, long headless) {}
