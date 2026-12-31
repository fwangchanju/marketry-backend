package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import kr.co.marketry.domain.stock.collector.UsaConstituents.Constituent;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class UsaConstituentsTest {
    private final List<Constituent> constituents = new UsaConstituents().all();

    @Test
    void S_AND_P_500은_회사당_티커_하나로_500종목이다() throws IOException {
        assertThat(allIn(UsaConstituents.SP500_RESOURCE)).hasSize(500);
    }

    @Test
    void 두_목록을_합쳐도_티커가_겹치지_않는다() {
        // 큰 종목이 S&P 500에 들어오면 usa-large-caps.csv에서 지워야 한다. 남겨 두면 같은 종목을 두 번 받는다.
        assertThat(constituents).extracting(Constituent::symbol).doesNotHaveDuplicates();
    }

    @Test
    void S_AND_P_500에_아직_없는_큰_미국_기업도_받는다() throws IOException {
        assertThat(allIn(UsaConstituents.LARGE_CAP_RESOURCE))
                .extracting(Constituent::symbol)
                .contains("SPCX", "ANT", "NET", "SNOW");
        assertThat(constituents).extracting(Constituent::symbol).contains("AAPL", "SPCX", "ANT");
    }

    @Test
    void 화면에는_S_AND_P_500_전부와_거래대금_200위_안의_다른_종목이_보인다() throws IOException {
        List<String> sp500 = allIn(UsaConstituents.SP500_RESOURCE).stream()
                .map(Constituent::symbol)
                .toList();
        List<String> screen =
                new UsaConstituents().top().stream().map(Constituent::symbol).toList();

        assertThat(screen).containsAll(sp500);
        assertThat(screen)
                .filteredOn(symbol -> sp500.contains(symbol) == false)
                .hasSize(23)
                .contains("SPCX", "ANT", "TSM", "ASML", "BABA", "PDD");
    }

    @Test
    void 본주를_다른_화면에서_보는_기업과_해외_은행_예탁증서는_화면에서만_뺀다() {
        assertThat(new UsaConstituents().top())
                .extracting(Constituent::symbol)
                .contains("TSM", "BABA", "PDD")
                .doesNotContain("TM", "SONY", "MUFG", "KB", "SHG", "ASX", "UMC", "CHT", "HSBC", "SAN");
        assertThat(constituents).extracting(Constituent::symbol).contains("TM", "KB", "ASX");
    }

    @Test
    void 해외_기업은_예탁증서_비율과_처음_한글_이름을_적는다() {
        assertThat(constituents)
                .filteredOn(item -> item.symbol().equals("TSM"))
                .singleElement()
                .satisfies(tsm -> {
                    assertThat(tsm.sharesPerUnit()).isEqualByComparingTo("5");
                    assertThat(tsm.koreanName()).isEqualTo("TSMC");
                });
        assertThat(constituents)
                .filteredOn(item -> item.symbol().equals("AAPL"))
                .singleElement()
                .satisfies(apple -> {
                    assertThat(apple.sharesPerUnit()).isEqualByComparingTo("1");
                    assertThat(apple.koreanName()).isNull();
                });
    }

    @Test
    void 예탁증서만_ADR로_표시한다() {
        List<String> adrs = constituents.stream()
                .filter(Constituent::adr)
                .map(Constituent::symbol)
                .toList();

        // 비율이 1인 예탁증서(NVO)는 넣고, 뉴욕 등록주(ASML)와 직접 상장한 해외 기업(SHOP·TTE)은 넣지 않는다.
        assertThat(adrs).contains("TSM", "NVO", "KB").doesNotContain("ASML", "SHOP", "TTE", "AAPL");
        assertThat(constituents)
                .filteredOn(item -> item.sharesPerUnit().compareTo(BigDecimal.ONE) != 0)
                .allMatch(Constituent::adr);
    }

    private static List<Constituent> allIn(String resource) throws IOException {
        return new UsaConstituents(new ClassPathResource(resource).getInputStream()).all();
    }

    @Test
    void 정기_변경으로_Alexandria와_Mosaic_대신_Cheniere와_Roivant가_목록에_있다() {
        // 2026-12-18 장 마감 뒤 S&P 500 정기 변경: ARE·MOS가 빠지고 LNG·ROIV가 들어온다(12/21 개장부터).
        assertThat(constituents).noneMatch(constituent -> constituent.symbol().equals("ARE"));
        assertThat(constituents).noneMatch(constituent -> constituent.symbol().equals("MOS"));
        assertThat(constituents)
                .anyMatch(constituent -> constituent.symbol().equals("LNG")
                        && constituent.name().equals("Cheniere Energy")
                        && constituent.dateAdded().equals("2026-12-21"));
        assertThat(constituents)
                .anyMatch(constituent -> constituent.symbol().equals("ROIV")
                        && constituent.name().equals("Roivant Sciences")
                        && constituent.dateAdded().equals("2026-12-21"));
    }

    @Test
    void 인수로_빠진_Bio_Techne_대신_Rocket_Companies가_목록에_있다() {
        // 2026-12-04 S&P 500이 Merck KGaA에 인수된 Bio-Techne(TECH)를 빼고 Rocket Companies(RKT)를 넣었다.
        assertThat(constituents).noneMatch(constituent -> constituent.symbol().equals("TECH"));
        assertThat(constituents)
                .anyMatch(constituent -> constituent.symbol().equals("RKT")
                        && constituent.name().equals("Rocket Companies")
                        && constituent.dateAdded().equals("2026-12-04"));
    }

    @Test
    void AES_자리에_들어온_SharkNinja가_목록에_있다() {
        // 2026-12-02 S&P 500이 AES를 빼고 SharkNinja(SN)를 넣었다.
        assertThat(constituents)
                .anyMatch(constituent -> constituent.symbol().equals("SN")
                        && constituent.name().equals("SharkNinja")
                        && constituent.dateAdded().equals("2026-12-02"));
    }

    @Test
    void 인수되어_상장_폐지된_AES는_목록에_없다() {
        // 2026-12-02 인수 완료로 S&P 500에서 빠지고 상장 폐지됐다. 남겨 두면 종가 확인이 매일 실패를 알린다.
        assertThat(constituents).noneMatch(constituent -> constituent.symbol().equals("AES"));
    }

    @Test
    void 같은_회사의_다른_클래스는_빼고_대표_티커만_둔다() {
        Set<String> symbols = new HashSet<>();
        constituents.forEach(constituent -> symbols.add(constituent.symbol()));

        assertThat(symbols).contains("GOOGL", "FOXA", "NWSA");
        assertThat(symbols).doesNotContain("GOOG", "FOX", "NWS");
    }

    @Test
    void 종목_코드는_야후_표기라서_점_대신_하이픈을_쓴다() {
        Set<String> symbols = new HashSet<>();
        constituents.forEach(constituent -> symbols.add(constituent.symbol()));

        assertThat(symbols).contains("BRK-B", "BF-B");
        assertThat(symbols).noneMatch(symbol -> symbol.contains("."));
    }

    @Test
    void 쉼표가_든_회사_이름은_큰따옴표를_풀어서_읽는다() {
        assertThat(UsaConstituents.splitFields("XYZ,\"Block, Inc.\",2025-07-23"))
                .containsExactly("XYZ", "Block, Inc.", "2025-07-23");
        // 목록 파일의 이름에서 Inc. 같은 법인 표기를 뺐으므로 쉼표가 든 이름은 더 없다. 파일에서는 정리된 이름으로 읽히는지만 본다.
        assertThat(constituents)
                .anyMatch(constituent ->
                        constituent.symbol().equals("XYZ") && constituent.name().equals("Block"));
    }

    @Test
    void 큰따옴표_두_개는_큰따옴표_한_개로_읽는다() {
        assertThat(UsaConstituents.splitFields("A,\"He said \"\"hi\"\"\",2020-01-01"))
                .containsExactly("A", "He said \"hi\"", "2020-01-01");
    }
}
