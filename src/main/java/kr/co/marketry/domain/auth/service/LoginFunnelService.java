package kr.co.marketry.domain.auth.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import kr.co.marketry.domain.auth.dto.AdminLoginFunnelResponse;
import kr.co.marketry.domain.auth.dto.LoginEventRequest;
import kr.co.marketry.domain.auth.repository.LoginFunnelRepository;
import kr.co.marketry.domain.auth.repository.LoginFunnelRepository.Row;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 로그인 단계 집계(2026-12-17). 가입이 없을 때 어디서 끊기는지 보려고 센다.
 * 창 열림·시작은 화면이 누를 때, 성공·취소·실패는 로그인 뒤 돌아온 화면이 보낸다. 집계 제외 브라우저와 관리자는 화면이 보내지 않는다.
 */
@Service
@RequiredArgsConstructor
public class LoginFunnelService {
    static final String OPEN = "OPEN";
    static final List<String> PROVIDERS = List.of("google", "naver", "kakao");
    private static final Set<String> PROVIDER_STEPS = Set.of("START", "SUCCESS", "CANCEL", "FAIL");
    private static final int MAX_DAYS = 30;

    private final LoginFunnelRepository repository;

    public void record(LocalDate today, LoginEventRequest event) {
        if (event == null || event.step() == null) {
            throw invalid();
        }
        if (OPEN.equals(event.step())) {
            if (event.provider() != null) {
                throw invalid();
            }
            repository.record(today, OPEN, "");
            return;
        }
        if (!PROVIDER_STEPS.contains(event.step())
                || event.provider() == null
                || !PROVIDERS.contains(event.provider())) {
            throw invalid();
        }
        repository.record(today, event.step(), event.provider());
    }

    public AdminLoginFunnelResponse summarize(LocalDate today, int days) {
        if (days < 1 || days > MAX_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 기간이 올바르지 않습니다.");
        }
        List<Row> rows = repository.sumByStepAndProvider(today.minusDays(days - 1L), today);
        List<AdminLoginFunnelResponse.Provider> byProvider = PROVIDERS.stream()
                .map(provider -> new AdminLoginFunnelResponse.Provider(
                        provider,
                        sum(rows, "START", provider),
                        sum(rows, "SUCCESS", provider),
                        sum(rows, "CANCEL", provider),
                        sum(rows, "FAIL", provider)))
                .toList();
        return new AdminLoginFunnelResponse(
                sum(rows, OPEN, null),
                sum(rows, "START", null),
                sum(rows, "SUCCESS", null),
                sum(rows, "CANCEL", null),
                sum(rows, "FAIL", null),
                byProvider);
    }

    public void purgeBefore(LocalDate before) {
        repository.purgeBefore(before);
    }

    private static long sum(List<Row> rows, String step, String provider) {
        return rows.stream()
                .filter(row -> row.step().equals(step) && (provider == null || provider.equals(row.provider())))
                .mapToLong(Row::count)
                .sum();
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "로그인 기록이 올바르지 않습니다.");
    }
}
