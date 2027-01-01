package kr.co.marketry.domain.auth.service;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.auth.enums.VisitorDevice;
import kr.co.marketry.domain.auth.enums.VisitorSource;
import kr.co.marketry.domain.auth.properties.AuthProperties;
import kr.co.marketry.domain.auth.repository.VisitorDailyRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 비회원 방문자 집계. 로그인하지 않고 들어온 사람을 하루에 한 번만 센다.
 * 방문자는 그날의 접속 IP와 브라우저 정보로 구분하되 그 값을 저장하지 않는다 — 날짜와 함께 서버 비밀값으로 해시한 값만 남기므로
 * 되돌릴 수 없고 다른 날의 방문과 이어지지 않는다. 쿠키는 쓰지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VisitorService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String KEY_PURPOSE = "visitor:";
    // 화면이 세션을 물을 때 처음 들어온 곳(document.referrer)과 주소의 utm_source를 실어 보낸다. 서버가 받는 Referer는 우리 사이트 자신이라 쓸 수 없다.
    private static final String REFERRER_HEADER = "X-Visit-Referrer";
    private static final String UTM_SOURCE_HEADER = "X-Visit-Source";
    // 관리자가 "이 브라우저는 세지 않기"를 켠 브라우저와 에이전트의 화면 확인 브라우저가 실어 보낸다. 사람·로봇 어느 쪽에도 세지 않는다.
    private static final String IGNORE_HEADER = "X-Visit-Ignore";
    // 화면이 사이트의 MOBILE 판정과 같은 기준으로 pc·mobile을 실어 보낸다(2026-12-04).
    private static final String DEVICE_HEADER = "X-Visit-Device";
    private static final Pattern BOT_PATTERN = Pattern.compile(
            "bot|crawl|spider|slurp|preview|monitor|uptime|curl|wget|python|java/|headless|facebookexternalhit|yeti|daumoa",
            // 네이버 검색 로봇은 Yeti, 다음 로봇은 daumoa 이름으로 접속한다. naver·daum 같은 넓은 이름은 네이버 앱 사용자까지 걸러서 넣지 않는다.
            Pattern.CASE_INSENSITIVE);
    // 관리자가 쓰는 AI 비서는 일반 브라우저처럼 들어와 주소의 꼬리표(utm_source)로만 알아본다. 사람 방문이 아니라 봇 접속으로 센다(2026-12-28 사용자 결정).
    // 새 비서는 꼬리표를 ai-이름(예: ai-duet)으로 주면 코드를 고치지 않아도 묶인다. 프론트의 adminAiVisit.ts와 같은 기준이다.
    private static final Set<String> ADMIN_AI_TAGS = Set.of("muse", "pickle");
    private static final String ADMIN_AI_TAG_PREFIX = "ai-";
    private static final String ADMIN_AI_BOT_NAME = "admin-ai";
    // 오늘 이미 기록한 방문자 — 같은 사람이 화면을 열 때마다 DB를 건드리지 않게 한다. 날짜가 바뀌면 비운다.
    private final Set<String> recordedToday = ConcurrentHashMap.newKeySet();
    private volatile LocalDate recordedDate;

    private final AuthProperties authProperties;
    private final VisitorDailyRepository visitorDailyRepository;

    /** 비회원 요청이면 오늘의 방문자로 기록한다. 로봇으로 보이는 요청은 센 수에서 뺀다. 기록에 실패해도 요청은 막지 않는다. */
    public void record(HttpServletRequest request) {
        record(request, LocalDateTime.now(Zone.KST.zoneId()));
    }

    void record(HttpServletRequest request, LocalDateTime now) {
        if ("1".equals(request.getHeader(IGNORE_HEADER))) {
            return;
        }
        String userAgent = request.getHeader("User-Agent");
        LocalDate today = now.toLocalDate();
        if (userAgent == null || userAgent.isBlank()) {
            return;
        }
        if (isAdminAi(request.getHeader(UTM_SOURCE_HEADER))) {
            recordBot(today, ADMIN_AI_BOT_NAME);
            return;
        }
        Matcher bot = BOT_PATTERN.matcher(userAgent);
        if (bot.find()) {
            recordBot(today, botName(userAgent, bot.group()));
            return;
        }
        String key = visitorKey(today, clientIp(request), userAgent);
        resetIfNewDay(today);
        if (!recordedToday.add(key)) {
            return;
        }
        try {
            visitorDailyRepository.recordVisit(
                    today,
                    now.getHour(),
                    key,
                    VisitorSource.from(request.getHeader(REFERRER_HEADER), request.getHeader(UTM_SOURCE_HEADER)),
                    VisitorDevice.from(request.getHeader(DEVICE_HEADER)));
        } catch (RuntimeException e) {
            recordedToday.remove(key);
            // 요청마다 불리므로 알림은 보내지 않고 기록만 남긴다. 예외 원문에는 저장하려던 값이 섞일 수 있어 종류만 적는다.
            log.warn("[비회원 방문 기록 실패] | context : {}", e.getClass().getSimpleName());
        }
    }

    private static boolean isAdminAi(String utmSource) {
        if (utmSource == null) {
            return false;
        }
        String tag = utmSource.strip().toLowerCase(Locale.ROOT);
        return ADMIN_AI_TAGS.contains(tag) || tag.startsWith(ADMIN_AI_TAG_PREFIX);
    }

    /** 사람이 쓰는 브라우저로 보이는지. 방문자 집계와 화면 열림 집계가 같은 기준을 쓴다. */
    public static boolean isPerson(String userAgent) {
        return userAgent != null
                && userAgent.isBlank() == false
                && BOT_PATTERN.matcher(userAgent).find() == false;
    }

    /**
     * 로봇 이름. 구글(Googlebot 등)·네이버(Yeti)·다음(Daumoa)·빙(bingbot)은 회사 이름으로, 나머지는 걸린 낱말로 남긴다.
     * Googlebot은 "bot" 낱말에 먼저 걸려 예전에는 다른 로봇과 "bot"으로 섞였다(2026-12-06 사용자 지시로 구분).
     * headless는 화면 확인용 자동 브라우저라 회사 이름보다 먼저 headless로 남긴다(일별 headless 집계가 이 이름을 쓴다).
     */
    static String botName(String userAgent, String matched) {
        String agent = userAgent.toLowerCase(Locale.ROOT);
        if (agent.contains("headless")) {
            return "headless";
        }
        if (agent.contains("google")) {
            return "google";
        }
        if (agent.contains("yeti")) {
            return "naver";
        }
        if (agent.contains("daumoa")) {
            return "daum";
        }
        if (agent.contains("bingbot")) {
            return "bing";
        }
        return matched.toLowerCase(Locale.ROOT);
    }

    // 로봇은 사람 방문 집계에 넣지 않고 날짜·로봇 이름별 횟수만 센다. 실패해도 요청은 막지 않는다.
    private void recordBot(LocalDate today, String name) {
        try {
            visitorDailyRepository.recordBotVisit(today, name);
        } catch (RuntimeException ignored) {
            // 로봇 횟수 기록 실패는 조용히 넘긴다(사람 방문 집계와 무관).
        }
    }

    /** 보관 기간이 지난 사람·로봇 방문 기록을 지운다. */
    @Transactional
    public int purgeOlderThan(int retentionDays) {
        LocalDate before = LocalDate.now(Zone.KST.zoneId()).minusDays(retentionDays);
        visitorDailyRepository.deleteBotVisitsBefore(before);
        return visitorDailyRepository.deleteVisitedBefore(before);
    }

    private void resetIfNewDay(LocalDate today) {
        if (!today.equals(recordedDate)) {
            synchronized (this) {
                if (!today.equals(recordedDate)) {
                    recordedToday.clear();
                    recordedDate = today;
                }
            }
        }
    }

    // nginx가 Cloudflare가 알려 준 실제 방문자 IP를 X-Real-IP로 넘긴다. 없으면(로컬 등) 연결 주소를 쓴다.
    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Real-IP");
        return forwarded == null || forwarded.isBlank() ? request.getRemoteAddr() : forwarded.strip();
    }

    String visitorKey(LocalDate date, String ip, String userAgent) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(
                    (KEY_PURPOSE + authProperties.getJwtSecret()).getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            String source = date + "|" + ip + "|" + userAgent.toLowerCase(Locale.ROOT);
            return HexFormat.of().formatHex(mac.doFinal(source.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
