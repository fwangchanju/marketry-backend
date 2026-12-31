package kr.co.marketry.domain.stock.collector;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 미국 시세 수집 대상 종목 목록. 회사당 대표 티커 하나만 둔다(구글은 GOOGL, 폭스는 FOXA, 뉴스코프는 NWSA).
 *
 * <p>파일이 둘이다. usa-constituents.csv는 S&amp;P 500이고 출처는 위키백과 "List of S&amp;P 500 companies"(CC BY-SA)다.
 * usa-large-caps.csv는 S&amp;P 500 밖에서 시가총액이 큰 미국 상장 종목이다(2026-12-25 사용자 결정). 지수에 들어올 때까지 기다리면 스페이스X·
 * 앤트로픽처럼 막 상장한 큰 종목이 지도에서 계속 빠진다. 해외 기업(TSM·ASML)도 넣고, 예탁증서는 shares_per_unit에 1주가 본국 주식 몇 주인지
 * 적는다. 비율이 1인 예탁증서(NVO)도 있어 예탁증서 여부는 adr 칸에 Y로 따로 적는다. 뉴욕 등록주(ASML)와 직접 상장한 해외 기업(SHOP)은 예탁증서가
 * 아니다. 종목 코드는 야후 표기(BRK-B)다.
 *
 * <p>시세는 두 파일의 종목을 모두 받고, 화면에는 usa-top-500.txt의 시가총액 상위 500개만 보인다. 500위 밖 종목의 시세와 분류를 남겨 두어야
 * 순위가 바뀔 때 다시 받거나 분류하지 않는다.
 *
 * <p>일본·한국·대만 기업의 예탁증서는 본주가 그 국가 화면에 있어 500개에서 뺀다. 미국에서 먼저 움직이는 TSMC만 남긴다. 중국은 쇼핑
 * 기업(BABA·PDD·JD)만 남긴다. 해외 대형 은행의 예탁증서도 뺀다(2026-12-31 사용자 결정). 뺀 자리는 다음 순위 종목으로 채웠으니 순위를 다시 매길 때도 이 기준을 지킨다.
 *
 * <p>S&amp;P가 종목을 바꾸면 목록을 직접 갱신해야 한다. 큰 종목이 S&amp;P 500에 들어오면 usa-large-caps.csv에서 지우고
 * usa-constituents.csv로 옮긴다. 두 파일에 같은 종목이 있으면 시험이 실패한다.
 */
@Component
public class UsaConstituents {
    static final String SP500_RESOURCE = "usa-constituents.csv";
    static final String LARGE_CAP_RESOURCE = "usa-large-caps.csv";
    private static final String TOP_RESOURCE = "usa-top-500.txt";

    private static final String ADR_MARK = "Y";

    private final List<Constituent> constituents;
    private final List<Constituent> top;

    @Autowired
    public UsaConstituents() {
        this.constituents = parseAll(openResource(SP500_RESOURCE), openResource(LARGE_CAP_RESOURCE));
        Set<String> topCodes = TopStockCodes.read(TOP_RESOURCE);
        this.top = constituents.stream()
                .filter(constituent -> topCodes.contains(constituent.symbol()))
                .toList();
    }

    /** 목록 파일 대신 다른 입력을 읽는 생성자. 테스트에서 작은 목록을 만들 때 쓴다. */
    public UsaConstituents(InputStream... files) {
        this.constituents = parseAll(files);
        this.top = constituents;
    }

    /** 시세를 받는 모든 종목. */
    public List<Constituent> all() {
        return constituents;
    }

    /** 화면에 보이는 시가총액 상위 종목. */
    public List<Constituent> top() {
        return top;
    }

    private static List<Constituent> parseAll(InputStream... files) {
        List<Constituent> all = new ArrayList<>();
        for (InputStream csv : files) {
            all.addAll(parse(csv));
        }
        return List.copyOf(all);
    }

    private static InputStream openResource(String resource) {
        try {
            return new ClassPathResource(resource).getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<Constituent> parse(InputStream csv) {
        List<Constituent> result = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(csv, StandardCharsets.UTF_8))) {
            reader.readLine();
            String line = reader.readLine();
            while (line != null) {
                List<String> fields = splitFields(line);
                result.add(toConstituent(fields));
                line = reader.readLine();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return result;
    }

    // S&P 500 파일은 앞의 세 칸만 있고, 한글 이름과 예탁증서 비율·여부는 usa-large-caps.csv에만 있다.
    private static Constituent toConstituent(List<String> fields) {
        if (fields.size() < 5) {
            return new Constituent(fields.get(0), fields.get(1), fields.get(2), null, BigDecimal.ONE, false);
        }
        return new Constituent(
                fields.get(0),
                fields.get(1),
                fields.get(2),
                fields.get(3),
                new BigDecimal(fields.get(4)),
                fields.size() > 5 && fields.get(5).equals(ADR_MARK));
    }

    /** 쉼표가 든 이름은 큰따옴표로 감싸 있고, 큰따옴표 두 개는 큰따옴표 한 개다. */
    static List<String> splitFields(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int index = 0; index < line.length(); index++) {
            char current = line.charAt(index);
            if (quoted && current == '"' && index + 1 < line.length() && line.charAt(index + 1) == '"') {
                field.append('"');
                index++;
            } else if (current == '"') {
                quoted = quoted == false;
            } else if (current == ',' && quoted == false) {
                fields.add(field.toString());
                field.setLength(0);
            } else {
                field.append(current);
            }
        }
        fields.add(field.toString());
        return fields;
    }

    /** koreanName은 관리자가 이름을 정하기 전에 쓰는 처음 이름이고, 없으면 null이다. */
    public record Constituent(
            String symbol, String name, String dateAdded, String koreanName, BigDecimal sharesPerUnit, boolean adr) {

        public Instrument instrument() {
            return Instrument.stock(Country.US, symbol, sharesPerUnit);
        }
    }
}
