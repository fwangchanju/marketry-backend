package kr.co.marketry.domain.stock.client;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.util.StockCode;
import kr.co.marketry.common.util.Strings;
import kr.co.marketry.domain.stock.dto.SectorCurrentPriceRequest;
import kr.co.marketry.domain.stock.dto.SectorCurrentPriceResponse;
import kr.co.marketry.domain.stock.dto.SectorPriceListRequest;
import kr.co.marketry.domain.stock.dto.SectorPriceListResponse;
import kr.co.marketry.domain.stock.enums.ExchangeType;
import kr.co.marketry.domain.stock.enums.StexType;
import kr.co.marketry.domain.stock.util.KiwoomValueParser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 키움의 한국 시세 연결 코드. 지수는 업종현재가(ka20001), 종목 시세는 업종별주가(ka20002)로 받는다. 키움의 시장·업종 번호와 종목 코드 꼬리는 여기서만
 * 다룬다.
 */
@Component
@RequiredArgsConstructor
public class KiwoomKoreaQuoteSource implements KoreaQuoteSource {
    private final KiwoomApiClient kiwoomApiClient;

    @Override
    public String sourceName() {
        return "kiwoom";
    }

    @Override
    public MarketOverview fetchMarketOverview(Market market) {
        var request = new SectorCurrentPriceRequest(MrktTp.from(market), IndsCd.from(market));
        SectorCurrentPriceResponse response =
                kiwoomApiClient.postForSnapshot(request, SectorCurrentPriceResponse.class);
        return new MarketOverview(
                KiwoomValueParser.parseBigDecimal(response.curPrc()).abs(),
                KiwoomValueParser.parseBigDecimal(response.predPre()),
                KiwoomValueParser.parseBigDecimal(response.fluRt()),
                KiwoomValueParser.parseBigDecimal(response.trdePrica()),
                Strings.trimToEmpty(response.mrktStatClsCode()),
                KiwoomValueParser.parseInt(response.rising()),
                KiwoomValueParser.parseInt(response.fall()),
                KiwoomValueParser.parseInt(response.stdns()),
                KiwoomValueParser.parseInt(response.upl()),
                KiwoomValueParser.parseInt(response.lst()));
    }

    @Override
    public List<StockPrice> fetchMarketPrices(Market market, LocalDateTime snapshotTime, Predicate<String> keep) {
        String stexTp = StexType.KRX_NXT.code(); // KRX+NXT 합산
        var request = new SectorPriceListRequest(MrktTp.from(market), IndsCd.from(market), stexTp);
        SectorPriceListResponse response = kiwoomApiClient.postForSnapshot(request, SectorPriceListResponse.class);

        if (response.items() == null || response.items().isEmpty()) {
            throw new BadRequestException(ErrorCode.KIWOOM_NO_DATA, request.apiId(), market, snapshotTime);
        }
        List<StockPrice> prices = new ArrayList<>();
        for (SectorPriceListResponse.StockItem item : response.items()) {
            String stockCode = StockCode.removeSuffix(item.stkCd());
            if (keep.test(stockCode) == false) {
                continue;
            }
            prices.add(new StockPrice(
                    stockCode,
                    ExchangeType.from(item.stkCd()),
                    Strings.trimToEmpty(item.stkNm()),
                    KiwoomValueParser.parseBigDecimal(item.curPrc()).abs(),
                    KiwoomValueParser.parseBigDecimal(item.predPre()),
                    KiwoomValueParser.parseBigDecimal(item.fluRt())));
        }
        if (prices.isEmpty()) {
            throw new BadRequestException(ErrorCode.KIWOOM_NO_DATA, request.apiId(), market, snapshotTime);
        }
        return prices;
    }

    private enum MrktTp {
        KOSPI("0"),
        KOSDAQ("1"); // ka20001/ka20002 mrkt_tp
        final String value;

        MrktTp(String value) {
            this.value = value;
        }

        static String from(Market market) {
            return switch (market) {
                case KOSPI -> KOSPI.value;
                case KOSDAQ -> KOSDAQ.value;
            };
        }
    }

    private enum IndsCd {
        KOSPI("001"),
        KOSDAQ("101"); // ka20001/ka20002 inds_cd
        final String value;

        IndsCd(String value) {
            this.value = value;
        }

        static String from(Market market) {
            return switch (market) {
                case KOSPI -> KOSPI.value;
                case KOSDAQ -> KOSDAQ.value;
            };
        }
    }
}
