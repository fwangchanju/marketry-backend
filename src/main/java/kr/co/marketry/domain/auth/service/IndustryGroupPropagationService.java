package kr.co.marketry.domain.auth.service;

import kr.co.marketry.common.event.IndustryInfoCreatedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class IndustryGroupPropagationService {

    private final JdbcTemplate jdbcTemplate;

    @EventListener
    @Transactional
    public void onIndustryInfoCreated(IndustryInfoCreatedEvent event) {
        IndustryUserSyncLock.acquire(jdbcTemplate);
        // INSERT ... SELECT + ON CONFLICT DO NOTHING — 전체 사용자에게 새 업종 그룹을 한 번에
        // 전파하는 집합 연산. JPA 엔티티를 사용자 수만큼 개별 생성하지 않고 DB에서 직접 처리한다.
        jdbcTemplate.update("""
                INSERT INTO mine_sector (user_id, market, parent_id, name, depth, is_excluded, created_at, updated_at)
                SELECT users.id, 'KOREA', NULL, ?, 0, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
                FROM users
                ON CONFLICT DO NOTHING
                """, event.name());
    }
}
