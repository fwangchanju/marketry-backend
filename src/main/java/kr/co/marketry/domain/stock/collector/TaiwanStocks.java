package kr.co.marketry.domain.stock.collector;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 대만 전 종목(상장·장외) 목록과 거래소 업종·MARKETRY 분류. 목록과 업종의 출처는 대만 증권거래소와 타이베이거래소의 공개 자료(2026-12-09 기준)다. 상장·폐지와 업종
 * 변경은 목록을 직접 갱신해야 한다. 상장 주식 수는 시가총액을 계산할 때 쓴다.
 */
@Component
public class TaiwanStocks {
    private static final String RESOURCE = "taiwan-stocks.csv";
    private static final String TOP_RESOURCE = "taiwan-top-500.txt";

    private final List<Stock> stocks;
    private final List<Stock> top;

    @Autowired
    public TaiwanStocks() {
        this.stocks = parse(openResource());
        Set<String> topCodes = Set.copyOf(ResourceLines.read(TOP_RESOURCE));
        this.top =
                stocks.stream().filter(stock -> topCodes.contains(stock.code())).toList();
    }

    /** 목록 파일 대신 다른 입력을 읽는 생성자. 테스트에서 작은 목록을 만들 때 쓴다. */
    public TaiwanStocks(InputStream csv) {
        this.stocks = parse(csv);
        this.top = stocks;
    }

    public List<Stock> all() {
        return stocks;
    }

    /** 화면에 보이는 시가총액 상위 종목(2026-12-25 사용자 결정, 상장·장외를 합쳐 500개). */
    public List<Stock> top() {
        return top;
    }

    private static InputStream openResource() {
        try {
            return new ClassPathResource(RESOURCE).getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<Stock> parse(InputStream csv) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(csv, StandardCharsets.UTF_8))) {
            return reader.lines()
                    .skip(1)
                    .map(UsaConstituents::splitFields)
                    .map(fields -> new Stock(
                            fields.get(0),
                            Listing.valueOf(fields.get(1)),
                            fields.get(2),
                            fields.get(3),
                            Long.parseLong(fields.get(4)),
                            emptyToNull(fields.get(5)),
                            emptyToNull(fields.get(6)),
                            emptyToNull(fields.get(7)),
                            fields.get(8)))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }

    /** TWSE는 상장(코스피 격), TPEX는 장외(코스닥 격)다. */
    public enum Listing {
        TWSE,
        TPEX
    }

    /** name은 영문명, nameKo는 한글명이다. industry는 거래소 업종, marketry로 시작하는 값은 MARKETRY 분류의 대·중·소분류다(없는 단계는 null). */
    public record Stock(
            String code,
            Listing listing,
            String name,
            String industry,
            long shares,
            String marketryGroup,
            String marketryIndustry,
            String marketrySubIndustry,
            String nameKo) {}
}
