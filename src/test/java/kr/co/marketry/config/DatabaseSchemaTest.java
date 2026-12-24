package kr.co.marketry.config;

import static org.assertj.core.api.Assertions.assertThat;

import kr.co.marketry.support.DatabaseTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** 앱이 뜨는 것 자체가 엔티티와 표가 맞는지의 검사다(ddl-auto=validate). 어긋나면 DB 시험 전체가 시작하지 못한다. */
class DatabaseSchemaTest extends DatabaseTest {

    @Autowired
    private Flyway flyway;

    @Test
    void 빈_DB에_마이그레이션을_처음부터_끝까지_적용한다() {
        assertThat(flyway.info().applied()).hasSizeGreaterThanOrEqualTo(61);
        assertThat(flyway.info().pending()).isEmpty();
    }
}
