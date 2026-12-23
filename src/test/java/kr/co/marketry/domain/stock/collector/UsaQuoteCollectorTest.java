package kr.co.marketry.domain.stock.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import kr.co.marketry.common.enums.Country;
import kr.co.marketry.domain.stock.client.Instrument;
import kr.co.marketry.domain.stock.client.QuoteSource;
import kr.co.marketry.domain.stock.client.QuoteSource.DailyBar;
import kr.co.marketry.domain.stock.client.QuoteSource.IndexSession;
import kr.co.marketry.domain.stock.client.QuoteSource.MarketValue;
import kr.co.marketry.domain.stock.client.QuoteSourceFixtures;
import kr.co.marketry.domain.stock.client.QuoteSources;
import kr.co.marketry.domain.stock.entity.MarketIndexDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockDaily;
import kr.co.marketry.domain.stock.entity.OverseasStockQuote;
import kr.co.marketry.domain.stock.entity.OverseasStockQuoteId;
import kr.co.marketry.domain.stock.exception.QuoteFetchException;
import kr.co.marketry.domain.stock.repository.MarketIndexDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockDailyRepository;
import kr.co.marketry.domain.stock.repository.OverseasStockQuoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

class UsaQuoteCollectorTest {
    private static final LocalDate DAY = LocalDate.of(2026, 11, 12);
    // 2026-11-12 16:00 EST = 21:00Z
    private static final Instant CLOSE = Instant.parse("2026-11-12T21:00:00Z");
    private static final Instant AFTER_DELAY = Instant.parse("2026-11-12T21:30:00Z");
    private static final LocalDateTime LAST_TIME = LocalDateTime.of(2026, 11, 11, 16, 0);

    private QuoteSource client;
    private OverseasStockQuoteRepository repository;
    private MarketIndexDailyRepository indexes;
    private OverseasStockDailyRepository dailies;

    @BeforeEach
    void setUp() {
        client = QuoteSourceFixtures.mockSource();
        repository = mock(OverseasStockQuoteRepository.class);
        indexes = mock(MarketIndexDailyRepository.class);
        dailies = mock(OverseasStockDailyRepository.class);
        when(client.fetchIndexSession(Instrument.index(Country.US))).thenReturn(new IndexSession(DAY, CLOSE));
    }

    @Test
    void 마감_후_대기_시간이_지나면_종가와_등락률과_시가총액을_저장한다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        assertThat(result.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 16, 0));
        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getId().getMarket()).isEqualTo("USA");
        assertThat(saved.getCurrentPrice()).isEqualByComparingTo("110.00");
        assertThat(saved.getLastPrice()).isEqualByComparingTo("100.00");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("10.00");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("1100000");
    }

    @Test
    void 그날_프리마켓_시세가_먼저_쌓여_있어도_종가를_저장하고_시가총액은_전_거래일_종가에서_잇는다() {
        // 가장 최근 시세는 그날 09:25 프리마켓(가격 105, 시가총액 1,050,000). 종가 기준은 전 거래일 16:00(가격 100, 시가총액 1,000,000)이다.
        LocalDateTime preMarket = LocalDateTime.of(2026, 11, 12, 9, 25);
        givenLast(preMarket, lastRow("AAPL", "105.00", "1050000"));
        when(repository.findSnapshotTimes("USA"))
                .thenReturn(List.of(LAST_TIME, LocalDateTime.of(2026, 11, 12, 9, 20), preMarket));
        when(repository.findAllByIdMarketAndIdSnapshotTime("USA", LAST_TIME))
                .thenReturn(List.of(OverseasStockQuote.create(
                        new OverseasStockQuoteId("USA", "AAPL", LAST_TIME),
                        new BigDecimal("100.00"),
                        new BigDecimal("95.00"),
                        new BigDecimal("5.26"),
                        new BigDecimal("1000000"))));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        assertThat(result.snapshotTime()).isEqualTo(LocalDateTime.of(2026, 11, 12, 16, 0));
        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getCurrentPrice()).isEqualByComparingTo("110.00");
        assertThat(saved.getLastPrice()).isEqualByComparingTo("100.00");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("1100000");
    }

    @Test
    void 마감_후_대기_시간이_지나기_전에는_저장하지_않는다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));

        UsaQuoteCollector.Result result =
                collector(AFTER_DELAY.minusSeconds(1), "AAPL").collect();

        assertThat(result.status()).isEqualTo(UsaQuoteCollector.Status.WAITING);
        assertThat(result.fetchFailed()).isFalse();
        verify(repository, never()).saveAll(any());
    }

    @Test
    void 야후가_이미_다음_거래일_종료_시각을_알려_줘도_그날_16시와_대기_시간이_지났으면_저장한다() {
        // 개장 전에는 최신 일봉이 11/12인데 종료 시각은 11/13 16:00 ET로 넘어가 있다.
        when(client.fetchIndexSession(Instrument.index(Country.US)))
                .thenReturn(new IndexSession(DAY, Instant.parse("2026-11-13T21:00:00Z")));
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));

        UsaQuoteCollector.Result result =
                collector(Instant.parse("2026-11-13T14:00:00Z"), "AAPL").collect();

        assertThat(result.saved()).isTrue();
    }

    @Test
    void 종료_시각이_다음_거래일로_넘어가_있어도_그날_16시_대기_시간_안에는_저장하지_않는다() {
        when(client.fetchIndexSession(Instrument.index(Country.US)))
                .thenReturn(new IndexSession(DAY, Instant.parse("2026-11-13T21:00:00Z")));
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));

        // 11/12 16:29 ET
        UsaQuoteCollector.Result result =
                collector(Instant.parse("2026-11-12T21:29:00Z"), "AAPL").collect();

        assertThat(result.status()).isEqualTo(UsaQuoteCollector.Status.WAITING);
        verify(repository, never()).saveAll(any());
    }

    @Test
    void 조기_마감일에는_그날_마감_시각에서_대기_시간이_지나면_저장한다() {
        // 2026-11-27 13:00 ET 조기 마감, 한국 시각 11/28 05:00 회차
        LocalDate earlyDay = LocalDate.parse("2026-11-27");
        when(client.fetchIndexSession(Instrument.index(Country.US)))
                .thenReturn(new IndexSession(earlyDay, Instant.parse("2026-11-27T18:00:00Z")));
        givenLast(LocalDateTime.parse("2026-11-25T16:00:00"), lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-25", "100"), bar("2026-11-27", "101"));
        givenIndexBars(bar("2026-11-27", "6000"));

        UsaQuoteCollector.Result result =
                collector(Instant.parse("2026-11-27T20:00:00Z"), "AAPL").collect();

        assertThat(result.saved()).isTrue();
        assertThat(result.missingIndexDays()).isEmpty();
    }

    @Test
    void 휴장일_다음_아침에는_이미_저장한_것으로_보고_휴장일_지수를_찾지_않는다() {
        // 2026-11-26 추수감사절 휴장, 한국 시각 11/27 07:00 회차. 야후의 종료 시각은 다음 거래일로 넘어가 있다.
        LocalDate lastDay = LocalDate.parse("2026-11-25");
        when(client.fetchIndexSession(Instrument.index(Country.US)))
                .thenReturn(new IndexSession(lastDay, Instant.parse("2026-11-27T18:00:00Z")));
        givenLast(lastDay.atTime(16, 0), lastRow("AAPL", "100.00", "1000000"));
        givenSnapshotDays("2026-11-24", "2026-11-25");
        givenIndexDays(LocalDate.parse("2026-11-24"), lastDay);

        UsaQuoteCollector.Result result =
                collector(Instant.parse("2026-11-26T22:00:00Z"), "AAPL").collect();

        assertThat(result.status()).isEqualTo(UsaQuoteCollector.Status.ALREADY_SAVED);
        assertThat(result.missingIndexDays()).isEmpty();
        verify(client, never()).fetchDailyBars(any(Instrument.class), any(), any());
    }

    @Test
    void 장_종료_시각이_최신_봉_날짜보다_앞서면_저장하지_않는다() {
        when(client.fetchIndexSession(Instrument.index(Country.US)))
                .thenReturn(new IndexSession(DAY, Instant.parse("2026-11-11T21:00:00Z")));
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));

        UsaQuoteCollector.Result result =
                collector(Instant.parse("2026-11-13T21:31:00Z"), "AAPL").collect();

        assertThat(result.status()).isEqualTo(UsaQuoteCollector.Status.WAITING);
        verify(repository, never()).saveAll(any());
    }

    @Test
    void 그_날짜를_이미_저장했으면_다시_저장하지_않는다() {
        givenLast(DAY.atTime(16, 0), lastRow("AAPL", "110.00", "1100000"));
        givenIndexDays(DAY);

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.status()).isEqualTo(UsaQuoteCollector.Status.ALREADY_SAVED);
        verify(repository, never()).saveAll(any());
        verify(client, never()).fetchDailyBars(any(Instrument.class), any(), any());
    }

    @Test
    void 종목은_이미_저장했는데_지수_종가가_없으면_지수만_다시_저장한다() {
        givenLast(DAY.atTime(16, 0), lastRow("AAPL", "110.00", "1100000"));
        givenIndexBars(bar("2026-11-12", "6000"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.status()).isEqualTo(UsaQuoteCollector.Status.ALREADY_SAVED);
        verify(repository, never()).saveAll(any());
        verify(client, never()).fetchDailyBars(eq(Instrument.stock(Country.US, "AAPL")), any(), any());
        ArgumentCaptor<MarketIndexDaily> captor = ArgumentCaptor.forClass(MarketIndexDaily.class);
        verify(indexes).save(captor.capture());
        assertThat(captor.getValue().getCloseValue()).isEqualByComparingTo("6000");
    }

    @Test
    void 종목도_지수도_이미_저장했으면_야후를_부르지_않는다() {
        givenLast(DAY.atTime(16, 0), lastRow("AAPL", "110.00", "1100000"));
        givenIndexDays(DAY);

        collector(AFTER_DELAY, "AAPL").collect();

        verify(client, never()).fetchDailyBars(any(Instrument.class), any(), any());
        verify(indexes, never()).save(any());
    }

    @Test
    void 지난_거래일의_지수가_비어_있으면_다음_날에도_다시_받아_채운다() {
        // 2026-11-11 지수를 그날 끝까지 받지 못했다.
        givenLast(DAY.atTime(16, 0), lastRow("AAPL", "110.00", "1100000"));
        givenSnapshotDays("2026-11-10", "2026-11-11", "2026-11-12");
        givenIndexDays(LocalDate.parse("2026-11-10"), DAY);
        givenIndexBars(bar("2026-11-11", "5950"), bar("2026-11-12", "6000"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.missingIndexDays()).isEmpty();
        ArgumentCaptor<MarketIndexDaily> captor = ArgumentCaptor.forClass(MarketIndexDaily.class);
        verify(indexes).save(captor.capture());
        assertThat(captor.getValue().getId().getTradeDate()).isEqualTo(LocalDate.parse("2026-11-11"));
        assertThat(captor.getValue().getCloseValue()).isEqualByComparingTo("5950");
        verify(client).fetchDailyBars(Instrument.index(Country.US), LocalDate.parse("2026-11-11"), DAY);
    }

    @Test
    void 종목을_새로_저장한_회차에서도_지난_거래일의_빈_지수를_함께_채운다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));
        givenSnapshotDays("2026-11-11", "2026-11-12");
        givenIndexDays();
        givenIndexBars(bar("2026-11-11", "5950"), bar("2026-11-12", "6000"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        verify(indexes, times(2)).save(any());
    }

    @Test
    void 야후가_여전히_지수를_주지_않는_날짜는_받은_날만_저장하고_빈_날짜로_알려_준다() {
        givenLast(DAY.atTime(16, 0), lastRow("AAPL", "110.00", "1100000"));
        givenSnapshotDays("2026-11-11", "2026-11-12");
        givenIndexDays();
        givenIndexBars(bar("2026-11-12", "6000"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.missingIndexDays()).containsExactly(LocalDate.parse("2026-11-11"));
        verify(indexes, times(1)).save(any());
    }

    @Test
    void 지수_조회가_실패하면_빈_날짜를_그대로_알려_준다() {
        givenLast(DAY.atTime(16, 0), lastRow("AAPL", "110.00", "1100000"));
        when(client.fetchDailyBars(eq(Instrument.index(Country.US)), any(), any()))
                .thenThrow(new IllegalStateException("야후 실패"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.status()).isEqualTo(UsaQuoteCollector.Status.ALREADY_SAVED);
        assertThat(result.missingIndexDays()).containsExactly(DAY);
    }

    @Test
    void 휴장일처럼_종목이_없는_날짜와_14일보다_오래된_날짜는_채우지_않는다() {
        givenLast(DAY.atTime(16, 0), lastRow("AAPL", "110.00", "1100000"));
        givenSnapshotDays("2026-10-28", "2026-10-29", "2026-11-12");
        givenIndexDays(LocalDate.parse("2026-10-29"), DAY);

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.missingIndexDays()).isEmpty();
        verify(client, never()).fetchDailyBars(any(Instrument.class), any(), any());
    }

    @Test
    void 기준_시세가_없으면_저장하지_않는다() {
        when(repository.findFirstByIdMarketOrderByIdSnapshotTimeDesc("USA")).thenReturn(Optional.empty());

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.status()).isEqualTo(UsaQuoteCollector.Status.NO_BASELINE);
        verify(repository, never()).saveAll(any());
    }

    @Test
    void 직전_거래일_봉이_비어_있으면_저장해_둔_종가를_전일_종가로_쓴다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        // 야후가 11/11 봉을 비워 줬다. 11/10 종가(90)를 전일 종가로 쓰면 등락률이 틀린다.
        givenBars("AAPL", bar("2026-11-10", "90"), bar("2026-11-12", "110"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getLastPrice()).isEqualByComparingTo("100.00");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("10.00");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("1100000");
        verify(client, never()).fetchQuote(any());
    }

    @Test
    void 직전_거래일_봉도_저장값도_없는_종목은_야후가_따로_주는_전일_종가를_쓴다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("LNG", bar("2026-11-10", "90"), bar("2026-11-12", "110"));
        when(client.fetchMarketValue(eq(Instrument.stock(Country.US, "LNG")), any(), any()))
                .thenReturn(new MarketValue(LocalDate.parse("2026-11-10"), new BigDecimal("900000")));
        givenPreviousClose("LNG", "110", "100");

        collector(AFTER_DELAY, "LNG").collect();

        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getLastPrice()).isEqualByComparingTo("100.00");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("10.00");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("1100000");
    }

    @Test
    void 직전_거래일_봉이_비고_분할이_의심되면_저장값_대신_야후의_전일_종가를_쓴다() {
        givenLast(LAST_TIME, lastRow("AAPL", "1000.00", "1000000"));
        givenBars("AAPL", bar("2026-11-12", "110"));
        givenPreviousClose("AAPL", "110", "100");

        collector(AFTER_DELAY, "AAPL").collect();

        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getLastPrice()).isEqualByComparingTo("100.00");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("1100000");
    }

    private void givenPreviousClose(String symbol, String price, String previousClose) {
        when(client.fetchQuote(Instrument.stock(Country.US, symbol)))
                .thenReturn(new QuoteSource.Quote(new BigDecimal(price), new BigDecimal(previousClose), CLOSE));
    }

    @Test
    void 일부_종목을_받지_못해도_90퍼센트_이상이면_받은_종목만_저장하고_빠진_종목은_채우지_않는다() {
        String[] symbols = {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J"};
        givenLast(LAST_TIME, rows(symbols));
        for (int index = 0; index < 9; index++) {
            givenBars(symbols[index], bar("2026-11-11", "100"), bar("2026-11-12", "101"));
        }
        // J는 오늘 봉이 없다.
        givenBars("J", bar("2026-11-11", "100"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, symbols).collect();

        assertThat(result.saved()).isTrue();
        assertThat(result.failureCount()).isEqualTo(1);
        assertThat(savedRows()).hasSize(9);
        assertThat(savedRows()).noneMatch(row -> row.getId().getStockCode().equals("J"));
    }

    @Test
    void 받은_종목이_90퍼센트_미만이면_아무것도_저장하지_않는다() {
        String[] symbols = {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J"};
        givenLast(LAST_TIME, rows(symbols));
        for (int index = 0; index < 8; index++) {
            givenBars(symbols[index], bar("2026-11-11", "100"), bar("2026-11-12", "101"));
        }
        givenBars("I", bar("2026-11-11", "100"));
        givenBars("J", bar("2026-11-11", "100"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, symbols).collect();

        assertThat(result.status()).isEqualTo(UsaQuoteCollector.Status.TOO_FEW);
        assertThat(result.fetchFailed()).isTrue();
        verify(repository, never()).saveAll(any());
    }

    @Test
    void 야후가_호출을_제한하면_나머지를_포기하고_저장하지_않는다() {
        String[] symbols = {"A", "B", "C"};
        givenLast(LAST_TIME, rows(symbols));
        givenBars("A", bar("2026-11-11", "100"), bar("2026-11-12", "101"));
        when(client.fetchDailyBars(eq(Instrument.stock(Country.US, "B")), any(), any()))
                .thenThrow(new QuoteFetchException(
                        "429 TOO_MANY_REQUESTS", true, new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS)));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, symbols).collect();

        assertThat(result.fetchFailed()).isTrue();
        assertThat(result.reason()).isEqualTo("야후 호출 제한");
        verify(client, never()).fetchDailyBars(eq(Instrument.stock(Country.US, "C")), any(), any());
        verify(repository, never()).saveAll(any());
    }

    @Test
    void 직전_저장이_며칠_전이어도_그_날짜_종가_대비로_시가총액을_잇고_전일_종가는_바로_앞_거래일을_쓴다() {
        LocalDateTime mondayClose = LocalDateTime.of(2026, 11, 9, 16, 0);
        givenLast(mondayClose, lastRow("AAPL", "100.00", "1000000"));
        givenBars(
                "AAPL",
                bar("2026-11-09", "100"),
                bar("2026-11-10", "105"),
                bar("2026-11-11", "108"),
                bar("2026-11-12", "110"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getLastPrice()).isEqualByComparingTo("108.00");
        assertThat(saved.getChangeRate()).isEqualByComparingTo("1.85");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("1100000");
    }

    @Test
    void 분할일에는_저장된_옛_가격이_아니라_같은_응답의_분할_반영_종가로_시가총액을_계산한다() {
        // 저장된 직전 종가는 분할 전 400이고, 야후 일봉은 분할 반영 값(100)으로 온다.
        givenLast(LAST_TIME, lastRow("AAPL", "400.00", "3200000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "101"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        OverseasStockQuote saved = savedRows().getFirst();
        assertThat(saved.getChangeRate()).isEqualByComparingTo("1.00");
        assertThat(saved.getTotalMarketValue()).isEqualByComparingTo("3232000");
    }

    @Test
    void 직전_스냅샷에_없던_종목은_야후_시가총액_날짜의_종가_대비로_환산한다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));
        givenBars("NEW", bar("2026-11-10", "50"), bar("2026-11-11", "52"), bar("2026-11-12", "55"));
        when(client.fetchMarketValue(eq(Instrument.stock(Country.US, "NEW")), any(), any()))
                .thenReturn(new MarketValue(LocalDate.of(2026, 11, 10), new BigDecimal("1000000")));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL", "NEW").collect();

        assertThat(result.saved()).isTrue();
        OverseasStockQuote added = savedRows().stream()
                .filter(row -> row.getId().getStockCode().equals("NEW"))
                .findFirst()
                .orElseThrow();
        assertThat(added.getTotalMarketValue()).isEqualByComparingTo("1100000");
    }

    @Test
    void 직전_스냅샷에_없던_종목은_일봉과_시가총액을_400일_구간에서_찾는다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));
        givenBars("NEW", bar("2025-10-02", "50"), bar("2026-11-11", "52"), bar("2026-11-12", "55"));
        // 야후 시가총액 기록이 2025-10-02에서 멈춘 종목
        when(client.fetchMarketValue(eq(Instrument.stock(Country.US, "NEW")), any(), any()))
                .thenReturn(new MarketValue(LocalDate.of(2025, 10, 2), new BigDecimal("1000000")));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL", "NEW").collect();

        assertThat(result.saved()).isTrue();
        ArgumentCaptor<LocalDate> barFrom = ArgumentCaptor.forClass(LocalDate.class);
        ArgumentCaptor<LocalDate> valueFrom = ArgumentCaptor.forClass(LocalDate.class);
        verify(client).fetchDailyBars(eq(Instrument.stock(Country.US, "NEW")), barFrom.capture(), any());
        verify(client).fetchMarketValue(eq(Instrument.stock(Country.US, "NEW")), valueFrom.capture(), any());
        assertThat(barFrom.getValue()).isEqualTo(DAY.minusDays(400));
        assertThat(valueFrom.getValue()).isEqualTo(DAY.minusDays(400));
        OverseasStockQuote added = savedRows().stream()
                .filter(row -> row.getId().getStockCode().equals("NEW"))
                .findFirst()
                .orElseThrow();
        assertThat(added.getTotalMarketValue()).isEqualByComparingTo("1100000");
    }

    @Test
    void 종목을_저장한_뒤_그날_S_P_500_지수_일봉도_저장한다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));
        givenIndexBars(bar("2026-11-12", "6000"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        ArgumentCaptor<MarketIndexDaily> captor = ArgumentCaptor.forClass(MarketIndexDaily.class);
        verify(indexes).save(captor.capture());
        assertThat(captor.getValue().getId().getMarket()).isEqualTo("SP500");
        assertThat(captor.getValue().getId().getTradeDate()).isEqualTo(DAY);
        assertThat(captor.getValue().getCloseValue()).isEqualByComparingTo("6000");
    }

    @Test
    void 종목을_저장하면_그날_일봉을_시가_고가_저가_거래량까지_저장한다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars(
                "AAPL",
                bar("2026-11-11", "100"),
                new DailyBar(
                        LocalDate.parse("2026-11-12"),
                        new BigDecimal("105"),
                        new BigDecimal("112"),
                        new BigDecimal("104"),
                        new BigDecimal("110"),
                        4321));
        givenIndexBars(bar("2026-11-12", "6000"));

        collector(AFTER_DELAY, "AAPL").collect();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<OverseasStockDaily>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(dailies).saveAll(captor.capture());
        OverseasStockDaily saved = captor.getValue().iterator().next();
        assertThat(saved.getId().getMarket()).isEqualTo("USA");
        assertThat(saved.getId().getStockCode()).isEqualTo("AAPL");
        assertThat(saved.getId().getTradeDate()).isEqualTo(DAY);
        assertThat(saved.getOpenPrice()).isEqualByComparingTo("105");
        assertThat(saved.getHighPrice()).isEqualByComparingTo("112");
        assertThat(saved.getLowPrice()).isEqualByComparingTo("104");
        assertThat(saved.getVolume()).isEqualTo(4321);
    }

    @Test
    void 일봉_저장이_실패해도_종목_저장_결과는_성공이다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));
        givenIndexBars(bar("2026-11-12", "6000"));
        when(dailies.saveAll(any())).thenThrow(new IllegalStateException("저장 실패"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        verify(indexes).save(any());
    }

    @Test
    void 지수_일봉이_없으면_지수는_저장하지_않고_종목_저장은_유지한다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));
        givenIndexBars(bar("2026-11-11", "5900"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        verify(indexes, never()).save(any());
    }

    @Test
    void 지수_저장이_실패해도_종목_저장_결과는_성공이다() {
        givenLast(LAST_TIME, lastRow("AAPL", "100.00", "1000000"));
        givenBars("AAPL", bar("2026-11-11", "100"), bar("2026-11-12", "110"));
        givenIndexBars(bar("2026-11-12", "6000"));
        when(indexes.save(any())).thenThrow(new IllegalStateException("저장 실패"));

        UsaQuoteCollector.Result result = collector(AFTER_DELAY, "AAPL").collect();

        assertThat(result.saved()).isTrue();
        verify(repository).saveAll(any());
    }

    private UsaQuoteCollector collector(Instant now, String... symbols) {
        StringBuilder csv = new StringBuilder("symbol,name,date_added\n");
        for (String symbol : symbols) {
            csv.append(symbol).append(",").append(symbol).append(" Inc,2020-01-01\n");
        }
        UsaConstituents constituents =
                new UsaConstituents(new ByteArrayInputStream(csv.toString().getBytes(StandardCharsets.UTF_8)));
        return new UsaQuoteCollector(
                QuoteSources.of(client),
                repository,
                indexes,
                dailies,
                constituents,
                Duration.ofMinutes(30),
                duration -> {},
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private void givenLast(LocalDateTime time, OverseasStockQuote... rows) {
        OverseasStockQuote first = rows[0];
        OverseasStockQuote latest = OverseasStockQuote.create(
                new OverseasStockQuoteId("USA", first.getId().getStockCode(), time),
                first.getCurrentPrice(),
                first.getLastPrice(),
                first.getChangeRate(),
                first.getTotalMarketValue());
        when(repository.findFirstByIdMarketOrderByIdSnapshotTimeDesc("USA")).thenReturn(Optional.of(latest));
        List<OverseasStockQuote> all = java.util.Arrays.stream(rows)
                .map(row -> OverseasStockQuote.create(
                        new OverseasStockQuoteId("USA", row.getId().getStockCode(), time),
                        row.getCurrentPrice(),
                        row.getLastPrice(),
                        row.getChangeRate(),
                        row.getTotalMarketValue()))
                .toList();
        when(repository.findAllByIdMarketAndIdSnapshotTime("USA", time)).thenReturn(all);
    }

    private void givenSnapshotDays(String... days) {
        when(repository.findSnapshotTimes("USA"))
                .thenReturn(java.util.Arrays.stream(days)
                        .map(day -> LocalDate.parse(day).atTime(16, 0))
                        .toList());
    }

    private void givenIndexDays(LocalDate... days) {
        when(indexes.findByIdMarketAndIdTradeDateBetweenOrderByIdTradeDateAsc(eq("SP500"), any(), any()))
                .thenReturn(java.util.Arrays.stream(days)
                        .map(day -> MarketIndexDaily.create(
                                "SP500",
                                day,
                                BigDecimal.ONE,
                                BigDecimal.ONE,
                                BigDecimal.ONE,
                                BigDecimal.ONE,
                                1L,
                                null,
                                LAST_TIME))
                        .toList());
    }

    private void givenIndexBars(DailyBar... bars) {
        when(client.fetchDailyBars(eq(Instrument.index(Country.US)), any(), any()))
                .thenReturn(List.of(bars));
    }

    private void givenBars(String symbol, DailyBar... bars) {
        when(client.fetchDailyBars(eq(Instrument.stock(Country.US, symbol)), any(), any()))
                .thenReturn(List.of(bars));
    }

    private List<OverseasStockQuote> savedRows() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OverseasStockQuote>> captor = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(captor.capture());
        return captor.getValue();
    }

    private static OverseasStockQuote[] rows(String... symbols) {
        OverseasStockQuote[] rows = new OverseasStockQuote[symbols.length];
        for (int index = 0; index < symbols.length; index++) {
            rows[index] = lastRow(symbols[index], "100.00", "1000000");
        }
        return rows;
    }

    private static OverseasStockQuote lastRow(String code, String price, String marketValue) {
        return OverseasStockQuote.create(
                new OverseasStockQuoteId("USA", code, LAST_TIME),
                new BigDecimal(price),
                new BigDecimal(price),
                BigDecimal.ZERO,
                new BigDecimal(marketValue));
    }

    private static DailyBar bar(String date, String close) {
        BigDecimal value = new BigDecimal(close);
        return new DailyBar(LocalDate.parse(date), value, value, value, value, 1000L);
    }
}
