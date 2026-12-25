package kr.co.marketry.domain.stock.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.MarketOverviewSnapshot;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.MarketOverviewSnapshotRepository;
import kr.co.marketry.support.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class IndexOpeningRepairDatabaseTest extends DatabaseTest {

    @Autowired
    private IndexOpeningRepairService service;

    @Autowired
    private MarketOverviewSnapshotRepository snapshotRepository;

    @Autowired
    private MarketIndexDailyRepository indexRepository;

    @Test
    void 전일_종가가_들어간_개장_칸만_시가로_바꾼다() {
        LocalDate date = LocalDate.of(2026, 4, 7);
        save(Market.KOSPI, date.atTime(9, 0), "200", "0");
        save(Market.KOSPI, date.atTime(9, 5), "200", "0");
        save(Market.KOSDAQ, date.atTime(9, 0), "103", "3");
        saveDaily(Market.KOSPI, date, "197");
        saveDaily(Market.KOSDAQ, date, "101");

        var changes = service.repair(date, date);

        assertThat(changes).hasSize(1);
        assertThat(changes.getFirst().before()).isEqualByComparingTo("200");
        MarketOverviewSnapshot opening = find(Market.KOSPI, date.atTime(9, 0));
        assertThat(opening.getIndexValue()).isEqualByComparingTo("197");
        assertThat(opening.getChangeValue()).isEqualByComparingTo("-3");
        assertThat(opening.getChangeRate()).isEqualByComparingTo("-1.5");
        assertThat(find(Market.KOSPI, date.atTime(9, 5)).getIndexValue()).isEqualByComparingTo("200");
        assertThat(find(Market.KOSDAQ, date.atTime(9, 0)).getIndexValue()).isEqualByComparingTo("103");
        assertThat(service.repair(date, date)).isEmpty();
    }

    @Test
    void 미리_보기는_저장값을_바꾸지_않는다() {
        LocalDate date = LocalDate.of(2026, 4, 8);
        save(Market.KOSPI, date.atTime(9, 0), "200", "0");
        saveDaily(Market.KOSPI, date, "210");

        assertThat(service.preview(date, date)).hasSize(1);

        assertThat(find(Market.KOSPI, date.atTime(9, 0)).getIndexValue()).isEqualByComparingTo("200");
    }

    @Test
    void 지수_일봉이_없는_날은_그대로_둔다() {
        LocalDate date = LocalDate.of(2026, 4, 9);
        save(Market.KOSPI, date.atTime(9, 0), "200", "0");

        assertThat(service.repair(date, date)).isEmpty();

        assertThat(find(Market.KOSPI, date.atTime(9, 0)).getIndexValue()).isEqualByComparingTo("200");
    }

    private void save(Market market, LocalDateTime time, String value, String change) {
        BigDecimal changed = new BigDecimal(change);
        snapshotRepository.save(MarketOverviewSnapshot.create(
                market, time, new BigDecimal(value), changed, changed, BigDecimal.ZERO, "", 0, 0, 0, 0, 0, time));
    }

    private void saveDaily(Market market, LocalDate date, String open) {
        BigDecimal value = new BigDecimal(open);
        indexRepository.save(
                MarketIndexDaily.create(market.name(), date, value, value, value, value, 1, 1L, date.atTime(16, 0)));
    }

    private MarketOverviewSnapshot find(Market market, LocalDateTime time) {
        return snapshotRepository.findBySnapshotTime(time).stream()
                .filter(snapshot -> snapshot.getMarketType() == market)
                .findFirst()
                .orElseThrow();
    }
}
