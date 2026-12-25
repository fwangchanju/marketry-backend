package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class TaiwanStocksTest {
    @Test
    void 이름에_쉼표가_있는_종목도_읽는다() {
        var stocks = new TaiwanStocks(new ByteArrayInputStream(
                "code,market,name,industry,shares,a,b,c,ko\n6488,TPEX,\"GWC, Ltd\",반도체,100,반도체,웨이퍼,,글로벌웨이퍼스\n"
                        .getBytes(StandardCharsets.UTF_8)));

        assertThat(stocks.all())
                .containsExactly(new TaiwanStocks.Stock(
                        "6488", TaiwanStocks.Listing.TPEX, "GWC, Ltd", "반도체", 100, "반도체", "웨이퍼", null, "글로벌웨이퍼스"));
    }

    @Test
    void 전_종목의_코드는_겹치지_않고_업종이_있다() {
        var stocks = new TaiwanStocks().all();

        assertThat(stocks).hasSize(1998);
        assertThat(stocks.stream().map(TaiwanStocks.Stock::code).collect(Collectors.toSet()))
                .hasSize(1998);
        assertThat(stocks).allSatisfy(stock -> {
            assertThat(stock.industry()).isNotBlank();
            assertThat(stock.name()).isNotBlank();
            assertThat(stock.shares()).isPositive();
        });
    }

    @Test
    void 화면에는_시가총액_상위_500종목만_보인다() {
        assertThat(new TaiwanStocks().top())
                .hasSize(500)
                .extracting(TaiwanStocks.Stock::code)
                .contains("2330", "2454");
    }

    @Test
    void MARKETRY_분류의_이름은_서로_겹치지_않는다() {
        // 화면이 이름으로 업종을 찾으므로 자리가 다른 업종은 이름도 달라야 한다.
        var pathsByName = new TaiwanStocks()
                .all().stream()
                        .flatMap(stock -> {
                            var path = Stream.of(
                                            stock.marketrySector(),
                                            stock.marketryIndustry(),
                                            stock.marketrySubIndustry())
                                    .filter(Objects::nonNull)
                                    .toList();
                            return IntStream.rangeClosed(1, path.size()).mapToObj(size -> path.subList(0, size));
                        })
                        .collect(Collectors.groupingBy(List::getLast, Collectors.toSet()));

        assertThat(pathsByName).allSatisfy((name, paths) -> assertThat(paths).hasSize(1));
    }
}
