package kr.co.marketry.domain.auth.dto;

import java.time.LocalDate;

/** 하루·로봇 이름별 접속 횟수. 통계 화면이 날짜별 막대를 로봇 회사별로 나눠 쌓는다(2026-12-06). 방문이 있는 날·이름만 온다. */
public record AdminBotDayNameCountResponse(LocalDate date, String name, long visits) {}
