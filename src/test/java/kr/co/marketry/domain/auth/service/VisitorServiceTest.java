package kr.co.marketry.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.LocalDate;
import java.time.LocalDateTime;
import kr.co.marketry.domain.auth.enums.VisitorDevice;
import kr.co.marketry.domain.auth.enums.VisitorSource;
import kr.co.marketry.domain.auth.properties.AuthProperties;
import kr.co.marketry.domain.auth.repository.VisitorDailyRepository;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

class VisitorServiceTest {

    private static final String BROWSER = "Mozilla/5.0 (Macintosh) AppleWebKit/605.1.15 Safari/605.1.15";

    private final VisitorDailyRepository repository = mock(VisitorDailyRepository.class);
    private final AuthProperties properties = new AuthProperties();
    private final VisitorService service;

    VisitorServiceTest() {
        properties.setJwtSecret("test-secret");
        service = new VisitorService(properties, repository);
    }

    private static MockHttpServletRequest request(String ip, String userAgent) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Real-IP", ip);
        if (userAgent != null) {
            request.addHeader("User-Agent", userAgent);
        }
        return request;
    }

    @Test
    void 방문_기록_정리는_트랜잭션에서_실행한다() {
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        TransactionStatus status = mock(TransactionStatus.class);
        org.mockito.Mockito.when(transactionManager.getTransaction(any())).thenReturn(status);
        ProxyFactory factory = new ProxyFactory(service);
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(transactionManager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        factory.addAdvice(interceptor);
        VisitorService transactionalService = (VisitorService) factory.getProxy();

        transactionalService.purgeOlderThan(180);

        var order = org.mockito.Mockito.inOrder(transactionManager, repository);
        order.verify(transactionManager).getTransaction(any());
        order.verify(repository).deleteVisitedBefore(any());
        order.verify(transactionManager).commit(status);
    }

    @Test
    void 세지_않기_표시가_있으면_사람도_로봇도_기록하지_않는다() {
        MockHttpServletRequest person = request("1.2.3.4", BROWSER);
        person.addHeader("X-Visit-Ignore", "1");
        MockHttpServletRequest headless = request("5.6.7.8", "Mozilla/5.0 HeadlessChrome/131.0");
        headless.addHeader("X-Visit-Ignore", "1");

        service.record(person);
        service.record(headless);

        verify(repository, never()).recordVisit(any(), anyInt(), anyString(), any(), any());
        verify(repository, never()).recordBotVisit(any(), anyString());
    }

    @Test
    void 관리자가_쓰는_AI_비서는_방문자가_아니라_봇으로_센다() {
        for (String tag : new String[] {"muse", " Pickle ", "ai-duet", "museum"}) {
            MockHttpServletRequest request = request("1.2.3.4", BROWSER);
            request.addHeader("X-Visit-Source", tag);
            service.record(request);
        }

        verify(repository, times(3)).recordBotVisit(any(), eq("admin-ai"));
        verify(repository, times(1)).recordVisit(any(), anyInt(), anyString(), eq(VisitorSource.OTHER), any());
    }

    @Test
    void 화면_종류_표시로_PC와_MOBILE을_나눠_기록한다() {
        MockHttpServletRequest mobile = request("1.2.3.4", BROWSER);
        mobile.addHeader("X-Visit-Device", "mobile");
        MockHttpServletRequest pc = request("5.6.7.8", BROWSER);
        pc.addHeader("X-Visit-Device", "pc");
        MockHttpServletRequest unknown = request("9.9.9.9", BROWSER);

        service.record(mobile);
        service.record(pc);
        service.record(unknown);

        verify(repository).recordVisit(any(), anyInt(), anyString(), any(), eq(VisitorDevice.MOBILE));
        verify(repository).recordVisit(any(), anyInt(), anyString(), any(), eq(VisitorDevice.PC));
        verify(repository).recordVisit(any(), anyInt(), anyString(), any(), isNull());
    }

    @Test
    void 그날_처음_들어온_시각만_기록한다() {
        service.record(request("1.2.3.4", BROWSER), LocalDateTime.of(2026, 12, 16, 9, 59));
        service.record(request("1.2.3.4", BROWSER), LocalDateTime.of(2026, 12, 16, 15, 0));
        service.record(request("1.2.3.4", BROWSER), LocalDateTime.of(2026, 12, 17, 0, 0));

        verify(repository, times(2)).recordVisit(any(), anyInt(), anyString(), any(), any());
        verify(repository).recordVisit(eq(LocalDate.of(2026, 12, 16)), eq(9), anyString(), any(), any());
        verify(repository).recordVisit(eq(LocalDate.of(2026, 12, 17)), eq(0), anyString(), any(), any());
    }

    @Test
    void 같은_방문자는_하루에_한_번만_기록한다() {
        service.record(request("1.2.3.4", BROWSER));
        service.record(request("1.2.3.4", BROWSER));

        verify(repository, times(1)).recordVisit(any(), anyInt(), anyString(), any(), any());
    }

    @Test
    void 처음_들어온_곳과_꼬리표로_출처를_정해_기록한다() {
        MockHttpServletRequest fromNaver = request("1.2.3.4", BROWSER);
        fromNaver.addHeader("X-Visit-Referrer", "https://search.naver.com/search.naver?query=marketry");
        MockHttpServletRequest tagged = request("5.6.7.8", BROWSER);
        tagged.addHeader("X-Visit-Source", "Google");
        MockHttpServletRequest direct = request("9.9.9.9", BROWSER);

        service.record(fromNaver);
        service.record(tagged);
        service.record(direct);

        verify(repository).recordVisit(any(), anyInt(), anyString(), eq(VisitorSource.NAVER), any());
        verify(repository).recordVisit(any(), anyInt(), anyString(), eq(VisitorSource.GOOGLE), any());
        verify(repository).recordVisit(any(), anyInt(), anyString(), eq(VisitorSource.DIRECT), any());
    }

    @Test
    void IP나_브라우저가_다르면_다른_방문자다() {
        service.record(request("1.2.3.4", BROWSER));
        service.record(request("5.6.7.8", BROWSER));
        service.record(request("1.2.3.4", BROWSER + " Edg/1"));

        verify(repository, times(3)).recordVisit(any(), anyInt(), anyString(), any(), any());
    }

    @Test
    void 로봇과_브라우저_정보가_없는_요청은_세지_않는다() {
        service.record(request("1.2.3.4", "Googlebot/2.1"));
        service.record(request("1.2.3.4", "curl/8.0"));
        service.record(request("1.2.3.4", null));

        verify(repository, never()).recordVisit(any(), anyInt(), anyString(), any(), any());
    }

    @Test
    void 검색_로봇은_사람_방문이_아니라_이름별_횟수로_센다() {
        service.record(request("1.2.3.4", "Mozilla/5.0 (compatible; Yeti/1.1; +http://naver.me/spd)"));
        service.record(request("5.6.7.8", "Mozilla/5.0 (compatible; Yeti/1.1; +http://naver.me/spd)"));
        service.record(request("1.2.3.4", "daumoa/3.0"));

        verify(repository, never()).recordVisit(any(), anyInt(), anyString(), any(), any());
        verify(repository, times(2)).recordBotVisit(any(), eq("naver"));
        verify(repository).recordBotVisit(any(), eq("daum"));
    }

    @Test
    void 구글과_빙_로봇은_회사_이름으로_headless는_headless로_센다() {
        service.record(request("1.2.3.4", "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)"));
        service.record(request("1.2.3.4", "Mozilla/5.0 (compatible; bingbot/2.0; +http://www.bing.com/bingbot.htm)"));
        service.record(request("1.2.3.4", "Mozilla/5.0 (Macintosh) AppleWebKit/537.36 HeadlessChrome/120.0"));
        service.record(request("1.2.3.4", "curl/8.0"));

        verify(repository).recordBotVisit(any(), eq("google"));
        verify(repository).recordBotVisit(any(), eq("bing"));
        verify(repository).recordBotVisit(any(), eq("headless"));
        verify(repository).recordBotVisit(any(), eq("curl"));
    }

    @Test
    void 네이버와_다음_검색_로봇은_세지_않지만_네이버_앱_브라우저는_센다() {
        service.record(request("1.2.3.4", "Mozilla/5.0 (compatible; Yeti/1.1; +http://naver.me/spd)"));
        service.record(request("1.2.3.4", "daumoa/3.0"));
        verify(repository, never()).recordVisit(any(), anyInt(), anyString(), any(), any());

        service.record(request(
                "1.2.3.4", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 NAVER(inapp; search; 2000; 14.0.0)"));
        verify(repository).recordVisit(any(), anyInt(), anyString(), any(), any());
    }

    @Test
    void 저장하는_값은_IP를_담지_않은_64자_해시이고_날짜마다_달라진다() {
        String today = service.visitorKey(LocalDate.of(2026, 10, 21), "1.2.3.4", BROWSER);
        String tomorrow = service.visitorKey(LocalDate.of(2026, 10, 22), "1.2.3.4", BROWSER);

        assertThat(today).hasSize(64).doesNotContain("1.2.3.4").isNotEqualTo(tomorrow);
    }

    @Test
    void 기록에_실패해도_예외를_던지지_않고_다음에_다시_시도한다() {
        doThrow(new IllegalStateException("db down"))
                .doNothing()
                .when(repository)
                .recordVisit(any(), anyInt(), anyString(), any(), any());

        service.record(request("1.2.3.4", BROWSER));
        service.record(request("1.2.3.4", BROWSER));

        verify(repository, times(2)).recordVisit(any(), anyInt(), anyString(), any(), any());
    }
}
