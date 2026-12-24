package kr.co.marketry.support;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.auth.entity.UserAccount;
import kr.co.marketry.domain.auth.enums.Role;
import kr.co.marketry.domain.auth.repository.UserAccountRepository;
import kr.co.marketry.domain.auth.service.AuthenticatedUserPrincipal;
import kr.co.marketry.domain.stock.entity.StockInfo;
import kr.co.marketry.domain.stock.repository.StockInfoRepository;
import kr.co.marketry.domain.stock.service.StockInfoCacheService;
import kr.co.marketry.runner.StartupRunner;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * 임시 PostgreSQL에 마이그레이션을 모두 적용하고 실제 서비스를 돌리는 시험의 바탕. Docker가 있어야 하고, 없으면 건너뛰지 않고 실패한다.
 *
 * <p>외래키가 커밋할 때 검사되므로({@code DEFERRABLE INITIALLY DEFERRED}) 시험에 {@code @Transactional}을 붙여 되돌리지 않는다.
 * DB 하나를 모든 시험이 같이 쓰니, 시험마다 새 회원과 새 종목을 만들고 자기가 만든 것만 확인한다.
 */
@SpringBootTest(
        properties = {
            // 마이그레이션 뒤에 소유자가 운영 DB에서 직접 한 변경까지 적용해 운영과 같은 구조로 만든다.
            "spring.flyway.locations=classpath:flyway,classpath:flyway-owner",
            "telegram.bot-token=test",
            "telegram.chat-id=test",
            "telegram.developer-chat-id=test",
            "auth.jwt-secret=database-test-only-secret-0123456789abcdef"
        })
@Import(DatabaseTest.PostgresConfiguration.class)
public abstract class DatabaseTest {

    private static final AtomicInteger STOCK_SEQUENCE = new AtomicInteger(900_000);

    // 앱이 켜질 때 환율을 받으러 외부로 나가므로 시작 작업은 돌리지 않는다.
    @MockitoBean
    private StartupRunner startupRunner;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private StockInfoRepository stockInfoRepository;

    @Autowired
    private StockInfoCacheService stockInfoCacheService;

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    protected Long createUser() {
        return userAccountRepository
                .save(UserAccount.create("database-test", UUID.randomUUID().toString(), null))
                .getId();
    }

    protected void loginAs(Long userId) {
        AuthenticatedUserPrincipal principal = new AuthenticatedUserPrincipal(userId, Role.USER);
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    protected String createKoreanStock() {
        String stockCode = String.valueOf(STOCK_SEQUENCE.getAndIncrement());
        stockInfoRepository.save(
                StockInfo.create(stockCode, "시험" + stockCode, Market.KOSPI, "0", null, 1_000L, null, false));
        stockInfoCacheService.evict();
        return stockCode;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresConfiguration {

        // 운영·로컬 DB와 같은 이미지다.
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:17-alpine");
        }
    }
}
