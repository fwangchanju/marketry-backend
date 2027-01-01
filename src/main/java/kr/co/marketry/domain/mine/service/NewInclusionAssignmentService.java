package kr.co.marketry.domain.mine.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import kr.co.marketry.domain.mine.entity.OverseasConstituent;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.OverseasConstituentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 일본·미국 지수에 새로 편입된 종목을 "신규 편입" 업종에 넣는다(한국의 신규 상장과 같은 역할, 2026-12-06 사용자 결정).
 * 대만은 전 종목을 다루므로 새로 상장한 종목을 "신규 상장" 업종에 넣는다.
 *
 * <p>종목 목록은 배포로만 바뀌므로 서버가 켜질 때 한 번 돈다. 이미 본 종목(overseas_constituent)과 지금 목록을 비교해 처음 보는 종목만 넣는다.
 * 대상은 그 시장에 배정이 하나라도 있는 사용자(내 기준을 쓰는 회원·MARKETRY 발행 계정)다. 이미 배정이 있는 종목은 건드리지 않는다.
 * 표가 비어 있으면(처음 켤 때) 지금 목록 전체를 본 것으로 기록만 하고 배정하지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NewInclusionAssignmentService {
    private static final List<ClassificationMarket> MARKETS =
            List.of(ClassificationMarket.JAPAN, ClassificationMarket.USA, ClassificationMarket.TAIWAN);

    private final ClassifiableStocks classifiableStocks;
    private final OverseasConstituentRepository overseasConstituentRepository;
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public int assignForAllUsers() {
        int assigned = 0;
        for (ClassificationMarket market : MARKETS) {
            assigned += assign(market);
        }
        return assigned;
    }

    private int assign(ClassificationMarket market) {
        Set<String> current = classifiableStocks.constituentCodes(market);
        List<OverseasConstituent> seenRows = overseasConstituentRepository.findAllByIdMarket(market);
        Set<String> seen =
                seenRows.stream().map(OverseasConstituent::getStockCode).collect(Collectors.toSet());

        // 빠진 종목은 지워 둔다 — 다시 편입되면 새로 본 종목으로 친다.
        List<OverseasConstituent> removed = seenRows.stream()
                .filter(row -> !current.contains(row.getStockCode()))
                .toList();
        overseasConstituentRepository.deleteAll(removed);

        Set<String> added = new HashSet<>(current);
        added.removeAll(seen);
        if (added.isEmpty()) {
            return 0;
        }
        overseasConstituentRepository.saveAll(added.stream()
                .map(code -> OverseasConstituent.create(market, code))
                .toList());
        if (seen.isEmpty()) {
            log.info("[신규 편입] {} 처음 기록 — 지금 목록 {}종목을 본 것으로만 기록했다", market, added.size());
            return 0;
        }

        // INSERT ... SELECT + ON CONFLICT DO NOTHING — 대상 사용자 전부에게 신규 편입 업종을 문장 하나로 확보하는 집합 연산이다.
        // DISTINCT가 있으면 NULL의 형을 정하지 못해 text가 되므로 bigint로 적는다(로컬에서 확인).
        jdbcTemplate.update("""
                INSERT INTO mine_sector (user_id, market, parent_id, name, depth, is_excluded, created_at, updated_at)
                SELECT DISTINCT assigned.user_id, ?, NULL::bigint, ?, 0, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
                FROM mine_stock_sector assigned
                WHERE assigned.market = ?
                ON CONFLICT DO NOTHING
                """, market.name(), market.newStockGroupName(), market.name());
        // INSERT ... SELECT + unnest — (대상 사용자 × 편입 종목)을 문장 하나로 배정한다. 이미 배정이 있으면 그대로 둔다.
        int assigned = jdbcTemplate.update("""
                INSERT INTO mine_stock_sector (user_id, market, stock_code, sector_id, created_at, updated_at)
                SELECT mine_group.user_id, mine_group.market, added.code, mine_group.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
                FROM mine_sector mine_group
                CROSS JOIN unnest(?::varchar[]) AS added(code)
                WHERE mine_group.market = ? AND mine_group.parent_id IS NULL AND mine_group.name = ?
                ON CONFLICT (user_id, stock_code) DO NOTHING
                """, (PreparedStatementSetter) statement -> {
            statement.setArray(
                    1,
                    statement
                            .getConnection()
                            .createArrayOf(
                                    "varchar",
                                    added.stream()
                                            .map(market::toStoredStockCode)
                                            .toArray()));
            statement.setString(2, market.name());
            statement.setString(3, market.newStockGroupName());
        });
        log.info(
                "[신규 편입] {} 편입 {}종목을 {}건 배정했다 | 종목={}",
                market,
                added.size(),
                assigned,
                added.stream().sorted().toList());
        return assigned;
    }
}
