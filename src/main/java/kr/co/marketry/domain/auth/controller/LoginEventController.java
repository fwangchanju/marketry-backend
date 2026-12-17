package kr.co.marketry.domain.auth.controller;

import kr.co.marketry.common.util.KstClock;
import kr.co.marketry.domain.auth.dto.LoginEventRequest;
import kr.co.marketry.domain.auth.service.LoginFunnelService;
import kr.co.marketry.domain.auth.service.VisitorService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 화면이 로그인 단계(창 열림·시작·성공·취소·실패)를 알린다. 로그인 전에도 보내므로 누구나 부를 수 있다. 로봇은 세지 않는다. */
@RestController
@RequestMapping("/api/metrics/login-events")
@RequiredArgsConstructor
public class LoginEventController {
    private final LoginFunnelService loginFunnelService;

    @PostMapping
    public ResponseEntity<Void> record(
            @RequestBody LoginEventRequest event,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        if (!VisitorService.isPerson(userAgent)) {
            return ResponseEntity.noContent().build();
        }
        loginFunnelService.record(KstClock.now().toLocalDate(), event);
        return ResponseEntity.noContent().build();
    }
}
