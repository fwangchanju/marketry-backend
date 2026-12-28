package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.ExtendedQuote;
import kr.co.marketry.domain.stock.client.QuoteSource.PricePoint;
import kr.co.marketry.domain.stock.client.QuoteSource.SessionTimes;
import kr.co.marketry.domain.stock.client.QuoteSourceFixtures;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.entity.OverseasIndexQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import kr.co.marketry.domain.stock.repository.OverseasIndexQuoteRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

class UsaIntradayCollectorTest {
    private final kr.co.marketry.domain.stock.service.OverseasSplitAdjuster splitAdjuster =
            org.mockito.Mockito.mock(kr.co.marketry.domain.stock.service.OverseasSplitAdjuster.class);
    // 2026-11-12(EST, UTC-5): 프리마켓 04:00 = 09:00Z, 정규장 09:30 = 14:30Z, 정규장 종료 16:00 = 21:00Z, 애프터마켓 종료 20:00 =
    // 01:00Z(다음 날)
    private static final SessionTimes SESSIONS = new SessionTimes(
            Instant.parse("2026-11-12T09:00:00Z"),
            Instant.parse("2026-11-12T14:30:00Z"),
            Instant.parse("2026-11-12T21:00:00Z"),
            Instant.parse("2026-11-13T01:00:00Z"));
    private static final LocalDateTime LAST_CLOSE = LocalDateTime.of(2026, 11, 11, 16, 0);
    private static final Instant IN_PRE_MARKET = Instant.parse("2026-11-12T13:12:00Z");

    private QuoteSource client;
    private OverseasStockQuoteRepository repository;
    private OverseasIndexQuoteRepository indexQuotes;

    @BeforeEach
    void setUp() {
        client = QuoteSourceFixtures.mockSource();
        repository = mock(OverseasStockQuoteRepository.class);
        indexQuotes = mock(OverseasIndexQuoteRepository.class);
    }

    @Test
    void 칸_시각_직전에_끝난_5분_봉의_값을_그_칸_끝_시각으로_전일_종가_대비_등락률과_함께_저장한다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        // 뉴욕 08:12에 받는다. 08:05~08:10 봉(13:05Z 시작)이 끝나 105, 08:10에 시작한 봉(13:10Z)은 아직 진행 중이라 쓰지 않는다.
        givenQuotes(quote("AAPL", "100", point("2026-11-12T13:05:00Z", "105"), point("2026-11-12T13:10:00Z", "106")));

        UsaIntradayCollector.Result result = collector(IN_PRE_MARKET, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        assertThat(result.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 8, 10));
        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getId().getSnapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 8, 10));
        assertThat(saved.getCurrentPrice()).isEqualByComparingTo("105.00");
        assertThat(saved.getLastPrice()).isEqualByComparingTo("100.00");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("5.00");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("1050000");
    }

    @Test
    void 프리마켓에_아직_거래가_없는_종목은_전일_종가_그대로_0퍼센트로_저장한다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"), row("MSFT", "200.00", "2000000"));
        // 전날 애프터마켓 가격(프리마켓 시작 전)은 쓰지 않는다.
        givenQuotes(
                quote("AAPL", "100", point("2026-11-12T13:10:00Z", "105")),
                quote("MSFT", "200", point("2026-11-12T00:55:00Z", "190")));

        collector(IN_PRE_MARKET, "AAPL", "MSFT").collect();

        OverseasStockQuote msft = savedRows().stream()
                .filter(row -> row.getId().getStockCode().equals("MSFT"))
                .findFirst()
                .orElseThrow();
        assertThat(msft.getCurrentPrice()).isEqualByComparingTo("200.00");
        assertThat(msft.getChangeRate()).isEqualByComparingTo("0.00");
        assertThat(msft.getTotalMarketValue()).isEqualByComparingTo("2000000");
    }

    @Test
    void 프리마켓_시작_전이나_애프터마켓_종료_뒤에는_저장하지_않는다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T13:10:00Z", "105")));

        UsaIntradayCollector.Result before =
                collector(Instant.parse("2026-11-12T08:59:00Z"), "AAPL").collect();
        UsaIntradayCollector.Result after =
                collector(Instant.parse("2026-11-13T01:06:00Z"), "AAPL").collect();

        assertThat(before.saved()).isFalse();
        assertThat(after.saved()).isFalse();
        verify(repository, never()).saveAll(anyList());
    }

    @Test
    void 애프터마켓_마지막_20시_칸에_19시55분_봉의_값을_저장한다() {
        givenLast(LocalDateTime.of(2026, 11, 12, 19, 55), row("AAPL", "107.00", "1070000"));
        // 19:50 봉(00:50Z) 107, 19:55~20:00 봉(00:55Z) 108. 뉴욕 20:02(한국 10:02)에 받는다.
        givenQuotes(quote("AAPL", "100", point("2026-11-13T00:50:00Z", "107"), point("2026-11-13T00:55:00Z", "108")));

        UsaIntradayCollector.Result result =
                collector(Instant.parse("2026-11-13T01:02:00Z"), "AAPL").collect();

        assertThat(result.saved()).isTrue();
        assertThat(result.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 20, 0));
        assertThat(savedRows().getFirst().getCurrentPrice()).isEqualByComparingTo("108.00");
    }

    @Test
    void 칸을_끝내는_봉이_아직_오지_않았으면_저장하지_않는다() {
        givenLast(LocalDateTime.of(2026, 11, 12, 8, 5), row("AAPL", "105.00", "1050000"));
        // 뉴욕 08:12인데 야후가 08:05 봉(13:05Z)까지 주지 않았다. 다음 회차가 빈 칸으로 채운다.
        givenQuotes(quote("AAPL", "100", point("2026-11-12T13:00:00Z", "104")));

        UsaIntradayCollector.Result result = collector(IN_PRE_MARKET, "AAPL").collect();

        assertThat(result.saved()).isFalse();
        assertThat(result.reason()).isEqualTo("새 시세가 없습니다");
        verify(repository, never()).saveAll(anyList());
    }

    @Test
    void 프리마켓_시작_04시_칸에는_첫_봉의_받은_시점_값을_저장하고_거래가_없는_종목은_0퍼센트로_저장한다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"), row("MSFT", "200.00", "2000000"));
        // 04:00에 시작한 첫 봉(09:00Z)의 04:02에 받은 값 103. MSFT는 전날 애프터마켓 값만 있다.
        givenQuotes(
                quote("AAPL", "100", point("2026-11-12T00:55:00Z", "98"), point("2026-11-12T09:00:00Z", "103")),
                quote("MSFT", "200", point("2026-11-12T00:55:00Z", "190")));

        UsaIntradayCollector.Result result =
                collector(Instant.parse("2026-11-12T09:02:00Z"), "AAPL", "MSFT").collect();

        assertThat(result.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 4, 0));
        assertThat(savedRows())
                .extracting(row -> row.getId().getStockCode(), row -> row.getChangeRate()
                        .doubleValue())
                .containsExactly(tuple("AAPL", 3.0), tuple("MSFT", 0.0));
    }

    @Test
    void 프리마켓_첫_봉이_아직_없으면_04시_칸을_저장하지_않는다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        // 전날 애프터마켓 값만 왔다.
        givenQuotes(quote("AAPL", "100", point("2026-11-12T00:55:00Z", "98")));

        UsaIntradayCollector.Result result =
                collector(Instant.parse("2026-11-12T09:02:00Z"), "AAPL").collect();

        assertThat(result.reason()).isEqualTo("새 시세가 없습니다");
        verify(repository, never()).saveAll(anyList());
    }

    @Test
    void 프리마켓_04시_칸_다음_04시05분_칸에는_끝난_첫_봉의_값을_저장한다() {
        givenLast(LocalDateTime.of(2026, 11, 12, 4, 0), row("AAPL", "103.00", "1030000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T09:00:00Z", "104"), point("2026-11-12T09:05:00Z", "105")));

        UsaIntradayCollector.Result result =
                collector(Instant.parse("2026-11-12T09:07:00Z"), "AAPL").collect();

        assertThat(result.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 4, 5));
        assertThat(savedRows().getFirst().getCurrentPrice()).isEqualByComparingTo("104.00");
    }

    @Test
    void 정규장_시작_09시30분_칸에는_개장_직후_정규장_첫_봉의_값을_저장한다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        // 09:25~09:30 프리마켓 봉(14:25Z) 101, 09:30에 시작한 정규장 첫 봉(14:30Z)은 09:32에 받은 시점 값 104
        givenQuotes(quote("AAPL", "100", point("2026-11-12T14:25:00Z", "101"), point("2026-11-12T14:30:00Z", "104")));

        UsaIntradayCollector.Result result =
                collector(Instant.parse("2026-11-12T14:32:00Z"), "AAPL").collect();

        assertThat(result.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 9, 30));
        assertThat(savedRows().getFirst().getCurrentPrice()).isEqualByComparingTo("104.00");
    }

    @Test
    void 정규장_첫_봉이_아직_없으면_09시30분_칸에_직전_값을_저장한다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T14:25:00Z", "101")));

        collector(Instant.parse("2026-11-12T14:32:00Z"), "AAPL").collect();

        assertThat(savedRows().getFirst().getCurrentPrice()).isEqualByComparingTo("101.00");
    }

    @Test
    void 건너뛴_09시30분_칸도_정규장_첫_봉의_값으로_채운다() {
        givenLast(LocalDateTime.of(2026, 11, 12, 9, 25), row("AAPL", "100.00", "1000000"));
        givenQuotes(quote(
                "AAPL",
                "100",
                point("2026-11-12T14:25:00Z", "101"),
                point("2026-11-12T14:30:00Z", "104"),
                point("2026-11-12T14:35:00Z", "106")));

        collector(Instant.parse("2026-11-12T14:42:00Z"), "AAPL").collect();

        OverseasStockQuote openSlot = savedRows().stream()
                .filter(row -> row.getId().getSnapshotTime().equals(LocalDateTime.of(2026, 11, 12, 9, 30)))
                .findFirst()
                .orElseThrow();
        assertThat(openSlot.getCurrentPrice()).isEqualByComparingTo("104.00");
    }

    @Test
    void 정규장과_애프터마켓에도_칸_시각_직전_봉의_값을_저장한다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        // 정규장 10:30 봉(15:30Z) 110, 16:00~16:05 봉(21:00Z) 108, 16:05에 시작한 봉(21:05Z)은 진행 중 107
        givenQuotes(quote(
                "AAPL",
                "100",
                point("2026-11-12T15:30:00Z", "110"),
                point("2026-11-12T21:00:00Z", "108"),
                point("2026-11-12T21:05:00Z", "107")));

        UsaIntradayCollector.Result afterHours =
                collector(Instant.parse("2026-11-12T21:08:00Z"), "AAPL").collect();

        assertThat(afterHours.saved()).isTrue();
        assertThat(afterHours.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 16, 5));
        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getCurrentPrice()).isEqualByComparingTo("108.00");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("8.00");
    }

    @Test
    void 애프터마켓_첫_칸이_16시이면_종가_줄을_덮어쓰지_않도록_저장하지_않는다() {
        givenLast(LocalDateTime.of(2026, 11, 12, 15, 55), row("AAPL", "110.00", "1100000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T20:55:00Z", "110"), point("2026-11-12T21:00:00Z", "109")));

        UsaIntradayCollector.Result result =
                collector(Instant.parse("2026-11-12T21:02:00Z"), "AAPL").collect();

        assertThat(result.saved()).isFalse();
        assertThat(result.reason()).startsWith("16:00 줄은 종가 수집이");
        verify(repository, never()).saveAll(anyList());
    }

    @Test
    void 조기_마감일에_종가_줄이_먼저_저장돼도_그보다_앞선_칸은_저장한다() {
        // 11/27처럼 13:00에 마감하는 날은 종가 수집이 한국 05:03(뉴욕 15:03)에 16:00 줄을 먼저 저장한다. 15:00 칸까지 저장된 상태에서 15:05 칸을 받는다.
        OverseasStockQuote close = OverseasStockQuote.create(
                new OverseasStockQuoteId("USA", "AAPL", LocalDateTime.of(2026, 11, 12, 16, 0)),
                new BigDecimal("110.00"),
                new BigDecimal("100.00"),
                new BigDecimal("10.00"),
                new BigDecimal("1100000"));
        OverseasStockQuote fifteenHundred = OverseasStockQuote.create(
                new OverseasStockQuoteId("USA", "AAPL", LocalDateTime.of(2026, 11, 12, 15, 0)),
                new BigDecimal("109.00"),
                new BigDecimal("100.00"),
                new BigDecimal("9.00"),
                new BigDecimal("1090000"));
        when(repository.findFirstByIdMarketAndIdSnapshotTimeLessThanEqualOrderByIdSnapshotTimeDesc(
                        "USA", LocalDateTime.of(2026, 11, 12, 15, 5)))
                .thenReturn(Optional.of(fifteenHundred));
        when(repository.findFirstByIdMarketOrderByIdSnapshotTimeDesc("USA")).thenReturn(Optional.of(close));
        when(repository.findAllByIdMarketAndIdSnapshotTime("USA", LocalDateTime.of(2026, 11, 12, 15, 0)))
                .thenReturn(List.of(fifteenHundred));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T20:00:00Z", "111"), point("2026-11-12T20:05:00Z", "112")));

        UsaIntradayCollector.Result result =
                collector(Instant.parse("2026-11-12T20:08:00Z"), "AAPL").collect();

        assertThat(result.saved()).isTrue();
        assertThat(result.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 15, 5));
        assertThat(savedRows().getFirst().getCurrentPrice()).isEqualByComparingTo("111.00");
    }

    @Test
    void 이미_저장한_시각보다_새_시세가_아니면_저장하지_않는다() {
        givenLast(LocalDateTime.of(2026, 11, 12, 8, 10), row("AAPL", "105.00", "1050000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T13:10:00Z", "105")));

        UsaIntradayCollector.Result result = collector(IN_PRE_MARKET, "AAPL").collect();

        assertThat(result.saved()).isFalse();
        assertThat(result.reason()).isEqualTo("새 시세가 없습니다");
    }

    @Test
    void 받은_종목이_90퍼센트_미만이면_저장하지_않는다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"), row("MSFT", "200.00", "2000000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T13:10:00Z", "105")));

        UsaIntradayCollector.Result result =
                collector(IN_PRE_MARKET, "AAPL", "MSFT").collect();

        assertThat(result.saved()).isFalse();
        verify(repository, never()).saveAll(anyList());
    }

    @Test
    void 장_시간_밖과_새_시세_없음은_실패로_세지_않고_응답_부족과_호출_제한은_실패로_센다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"), row("MSFT", "200.00", "2000000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T13:10:00Z", "105")));

        UsaIntradayCollector.Result tooFew =
                collector(IN_PRE_MARKET, "AAPL", "MSFT").collect();
        UsaIntradayCollector.Result outside =
                collector(Instant.parse("2026-11-12T08:59:00Z"), "AAPL").collect();

        assertThat(tooFew.fetchFailed()).isTrue();
        assertThat(outside.fetchFailed()).isFalse();
    }

    @Test
    void 종목을_20개씩_묶어_부르고_야후가_호출을_제한하면_나머지_묶음은_부르지_않는다() {
        List<String> symbols = new ArrayList<>();
        for (int index = 0; index < 45; index++) {
            symbols.add("S" + index);
        }
        when(client.fetchIntradayQuotes(anyList()))
                .thenThrow(new QuoteFetchException(
                        "429 TOO_MANY_REQUESTS",
                        true,
                        HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "limit", null, null, null)));

        UsaIntradayCollector.Result result =
                collector(IN_PRE_MARKET, symbols.toArray(String[]::new)).collect();

        assertThat(result.saved()).isFalse();
        assertThat(result.reason()).startsWith("야후 호출 제한");
        verify(client, times(1)).fetchIntradayQuotes(anyList());
    }

    @Test
    void 묶음은_최대_20종목이다() {
        List<String> symbols = new ArrayList<>();
        for (int index = 0; index < 45; index++) {
            symbols.add("S" + index);
        }
        when(client.fetchIntradayQuotes(anyList())).thenReturn(List.of());

        collector(IN_PRE_MARKET, symbols.toArray(String[]::new)).collect();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Instrument>> captor = ArgumentCaptor.forClass(List.class);
        verify(client, times(3)).fetchIntradayQuotes(captor.capture());
        assertThat(captor.getAllValues()).extracting(List::size).containsExactly(20, 20, 5);
    }

    @Test
    void 종목을_저장하면_같은_시각의_SP500_지수_값도_저장한다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T13:10:00Z", "105")));
        when(client.fetchQuote(Instrument.index(Country.US)))
                .thenReturn(new QuoteSource.Quote(new BigDecimal("5100.00"), new BigDecimal("5000.00"), IN_PRE_MARKET));
        // 오늘 정규장 거래 전이라 지수의 5분 값이 없으면 지금 값을 쓴다.
        when(client.fetchIntradayQuotes(List.of(Instrument.index(Country.US))))
                .thenReturn(List.of(quote(Instrument.index(Country.US).code(), "5000")));

        collector(IN_PRE_MARKET, "AAPL").collect();

        ArgumentCaptor<OverseasIndexQuote> captor = ArgumentCaptor.forClass(OverseasIndexQuote.class);
        verify(indexQuotes).save(captor.capture());
        assertThat(captor.getValue().getId().getMarket()).isEqualTo("SP500");
        assertThat(captor.getValue().getId().getSnapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 8, 10));
        assertThat(captor.getValue().getChangeRate()).isEqualByComparingTo("2.00");
    }

    @Test
    void 지수도_칸_시각_직전에_끝난_5분_봉의_값을_저장한다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T15:30:00Z", "105"), point("2026-11-12T15:35:00Z", "106")));
        when(client.fetchQuote(Instrument.index(Country.US)))
                .thenReturn(new QuoteSource.Quote(new BigDecimal("5160.00"), new BigDecimal("5000.00"), IN_PRE_MARKET));
        when(client.fetchIntradayQuotes(List.of(Instrument.index(Country.US))))
                .thenReturn(List.of(quote(
                        Instrument.index(Country.US).code(),
                        "5000",
                        point("2026-11-12T15:30:00Z", "5150"),
                        point("2026-11-12T15:35:00Z", "5160"))));

        collector(Instant.parse("2026-11-12T15:37:00Z"), "AAPL").collect();

        ArgumentCaptor<OverseasIndexQuote> captor = ArgumentCaptor.forClass(OverseasIndexQuote.class);
        verify(indexQuotes).save(captor.capture());
        assertThat(captor.getValue().getId().getSnapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 10, 35));
        assertThat(captor.getValue().getCurrentValue()).isEqualByComparingTo("5150.00");
        assertThat(captor.getValue().getChangeRate()).isEqualByComparingTo("3.00");
    }

    @Test
    void 지수를_받지_못해도_종목_저장은_성공한다() {
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        givenQuotes(quote("AAPL", "100", point("2026-11-12T13:10:00Z", "105")));
        when(client.fetchQuote(Instrument.index(Country.US))).thenThrow(new IllegalStateException("실패"));

        assertThat(collector(IN_PRE_MARKET, "AAPL").collect().saved()).isTrue();
        verify(indexQuotes, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 프리마켓_등락률은_야후의_전일_종가가_아니라_저장된_어제_종가를_기준으로_한다() {
        // 11/11 16:00 종가 줄 100. 프리마켓 동안 야후는 전일 종가를 그저께 값(95)으로 준다(2026-12-03 NVDA 확인).
        givenLast(LAST_CLOSE, row("AAPL", "100.00", "1000000"));
        givenQuotes(quote("AAPL", "95", point("2026-11-12T13:05:00Z", "105")));

        collector(IN_PRE_MARKET, "AAPL").collect();

        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getLastPrice()).isEqualByComparingTo("100.00");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("5.00");
    }

    @Test
    void 저장된_어제_종가가_없으면_야후의_전일_종가를_쓴다() {
        // 직전 시세는 오늘 08:05 줄뿐이고 앞선 16:00 종가 줄은 없다.
        givenLast(LocalDateTime.of(2026, 11, 12, 8, 5), row("AAPL", "100.00", "1000000"));
        givenQuotes(quote("AAPL", "95", point("2026-11-12T13:05:00Z", "105")));

        collector(IN_PRE_MARKET, "AAPL").collect();

        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getLastPrice()).isEqualByComparingTo("95.00");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("10.53");
    }

    @Test
    void 직전_칸에_없는_새_종목은_그_종목의_가장_최근_줄을_시가총액_기준으로_삼아_저장한다() {
        // 직전 칸(08:05)에는 AAPL만 있다. 새로 편입된 NEW는 종가 수집이 넣은 11/11 16:00 줄만 있다(2026-12-04 SN·RKT).
        givenLast(LocalDateTime.of(2026, 11, 12, 8, 5), row("AAPL", "100.00", "1000000"));
        OverseasStockQuote newClose = OverseasStockQuote.create(
                new OverseasStockQuoteId("USA", "NEW", LAST_CLOSE),
                new BigDecimal("50.00"),
                new BigDecimal("48.00"),
                new BigDecimal("4.17"),
                new BigDecimal("500000"));
        when(repository.findFirstByIdMarketAndIdStockCodeAndIdSnapshotTimeLessThanOrderByIdSnapshotTimeDesc(
                        eq("USA"), eq("NEW"), any()))
                .thenReturn(Optional.of(newClose));
        givenQuotes(
                quote("AAPL", "100", point("2026-11-12T13:05:00Z", "105")),
                quote("NEW", "50", point("2026-11-12T13:05:00Z", "55")));

        UsaIntradayCollector.Result result =
                collector(IN_PRE_MARKET, "AAPL", "NEW").collect();

        assertThat(result.saved()).isTrue();
        OverseasStockQuote saved = savedRows().stream()
                .filter(row -> row.getId().getStockCode().equals("NEW"))
                .findFirst()
                .orElseThrow();
        assertThat(saved.getCurrentPrice()).isEqualByComparingTo("55.00");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("550000");
    }

    @Test
    void 건너뛴_칸은_그_칸의_가격으로_함께_저장한다() {
        // 08:05 칸까지 저장됐는데 야후가 08:10 봉을 늦게 줘서 그 회차를 넘겼다. 다음 회차는 08:15 봉까지 받는다(2026-12-01 12:10 뉴욕 같은 경우).
        givenLast(LocalDateTime.of(2026, 11, 12, 8, 5), row("AAPL", "100.00", "1000000"));
        givenQuotes(quote(
                "AAPL",
                "100",
                point("2026-11-12T13:05:00Z", "101"),
                point("2026-11-12T13:10:00Z", "102"),
                point("2026-11-12T13:15:00Z", "103")));

        UsaIntradayCollector.Result result =
                collector(Instant.parse("2026-11-12T13:17:00Z"), "AAPL").collect();

        assertThat(result.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 8, 15));
        assertThat(savedRows())
                .extracting(row -> row.getId().getSnapshotTime().toLocalTime().toString(), row -> row.getCurrentPrice()
                        .toPlainString())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("08:10", "101.00"),
                        org.assertj.core.groups.Tuple.tuple("08:15", "102.00"));
    }

    @Test
    void 다른_날이거나_한_시간보다_길게_빈_칸은_채우지_않는다() {
        assertThat(UsaIntradayCollector.skippedSlots(
                        LocalDateTime.of(2026, 11, 11, 19, 55), LocalDateTime.of(2026, 11, 12, 4, 0)))
                .isEmpty();
        assertThat(UsaIntradayCollector.skippedSlots(
                        LocalDateTime.of(2026, 11, 12, 8, 0), LocalDateTime.of(2026, 11, 12, 9, 30)))
                .isEmpty();
        assertThat(UsaIntradayCollector.skippedSlots(
                        LocalDateTime.of(2026, 11, 12, 15, 50), LocalDateTime.of(2026, 11, 12, 16, 10)))
                .containsExactly(LocalDateTime.of(2026, 11, 12, 15, 55), LocalDateTime.of(2026, 11, 12, 16, 5));
    }

    private UsaIntradayCollector collector(Instant now, String... symbols) {
        StringBuilder csv = new StringBuilder("symbol,name,date_added\n");
        for (String symbol : symbols) {
            csv.append(symbol).append(",").append(symbol).append(" Inc,2020-01-01\n");
        }
        UsaConstituents constituents =
                new UsaConstituents(new ByteArrayInputStream(csv.toString().getBytes(StandardCharsets.UTF_8)));
        return new UsaIntradayCollector(
                QuoteSources.of(client),
                repository,
                indexQuotes,
                constituents,
                splitAdjuster,
                duration -> {},
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private void givenLast(LocalDateTime time, OverseasStockQuote... rows) {
        List<OverseasStockQuote> all = new ArrayList<>();
        for (OverseasStockQuote row : rows) {
            all.add(OverseasStockQuote.create(
                    new OverseasStockQuoteId("USA", row.getId().getStockCode(), time),
                    row.getCurrentPrice(),
                    row.getLastPrice(),
                    row.getChangeRate(),
                    row.getTotalMarketValue()));
        }
        when(repository.findFirstByIdMarketAndIdSnapshotTimeLessThanEqualOrderByIdSnapshotTimeDesc(eq("USA"), any()))
                .thenAnswer(call -> ((LocalDateTime) call.getArgument(1)).isBefore(time)
                        ? Optional.empty()
                        : Optional.of(all.getFirst()));
        when(repository.findAllByIdMarketAndIdSnapshotTime("USA", time)).thenReturn(all);
    }

    private void givenQuotes(ExtendedQuote... quotes) {
        when(client.fetchIntradayQuotes(anyList())).thenReturn(List.of(quotes));
    }

    @SuppressWarnings("unchecked")
    private List<OverseasStockQuote> savedRows() {
        ArgumentCaptor<List<OverseasStockQuote>> captor = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(captor.capture());
        return captor.getValue();
    }

    private static OverseasStockQuote row(String code, String price, String marketValue) {
        return OverseasStockQuote.create(
                new OverseasStockQuoteId("USA", code, LAST_CLOSE),
                new BigDecimal(price),
                new BigDecimal(price),
                BigDecimal.ZERO,
                new BigDecimal(marketValue));
    }

    private static ExtendedQuote quote(String symbol, String previousClose, PricePoint... points) {
        return new ExtendedQuote(symbol, new BigDecimal(previousClose), SESSIONS, List.of(points));
    }

    private static PricePoint point(String time, String price) {
        return new PricePoint(Instant.parse(time), new BigDecimal(price));
    }
}
