package kr.co.marketry.domain.mine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import kr.co.marketry.common.enums.Market;
import kr.co.marketry.common.exception.ConflictException;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.auth.enums.Role;
import kr.co.marketry.domain.auth.service.AuthenticatedUserPrincipal;
import kr.co.marketry.domain.mine.dto.ClassificationUploadRequest;
import kr.co.marketry.domain.mine.entity.MineSector;
import kr.co.marketry.domain.mine.entity.MineStockSector;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.repository.MineSectorRepository;
import kr.co.marketry.domain.mine.repository.MineStockAliasRepository;
import kr.co.marketry.domain.mine.repository.MineStockSectorRepository;
import kr.co.marketry.domain.setting.repository.MarketValueTierThresholdRepository;
import kr.co.marketry.domain.setting.service.MarketValueTierThresholdService;
import kr.co.marketry.domain.stock.collector.TaiwanStocks;
import kr.co.marketry.domain.stock.collector.UsaConstituents;
import kr.co.marketry.domain.stock.entity.StockInfo;
import kr.co.marketry.domain.stock.repository.IndustryInfoRepository;
import kr.co.marketry.domain.stock.repository.StockIndustryOverrideRepository;
import kr.co.marketry.domain.stock.repository.StockInfoRepository;
import kr.co.marketry.domain.stock.service.SectorPriceSnapshotService;
import kr.co.marketry.domain.stock.service.StockIndustryNameResolver;
import kr.co.marketry.domain.stock.service.StockInfoCacheService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

class MineStockSectorServiceTest {

    private static final long USER_ID = 41L;
    private static final long SECTOR_ID = 12L;

    private final MineStockSectorRepository stockSectorRepository = Mockito.mock(MineStockSectorRepository.class);
    private final MineStockAliasRepository stockAliasRepository = Mockito.mock(MineStockAliasRepository.class);
    private final MineSectorRepository sectorRepository = Mockito.mock(MineSectorRepository.class);
    private final StockInfoCacheService stockInfoCacheService = Mockito.mock(StockInfoCacheService.class);
    private final SectorPriceSnapshotService sectorPriceSnapshotService =
            Mockito.mock(SectorPriceSnapshotService.class);
    private final MarketValueTierThresholdService valueTierService =
            new MarketValueTierThresholdService(Mockito.mock(MarketValueTierThresholdRepository.class));
    private final IndustryInfoRepository industryInfoRepository = Mockito.mock(IndustryInfoRepository.class);
    private final JdbcTemplate jdbcTemplate = Mockito.mock(JdbcTemplate.class);
    private final ProtectedSectorService protectedSectorService = Mockito.mock(ProtectedSectorService.class);
    private final SuspendedStockClassificationService suspendedClassification =
            Mockito.mock(SuspendedStockClassificationService.class);
    private final MineStockSectorService service = new MineStockSectorService(
            stockSectorRepository,
            stockAliasRepository,
            sectorRepository,
            stockInfoCacheService,
            new ClassifiableStocks(
                    stockInfoCacheService,
                    Mockito.mock(StockInfoRepository.class),
                    new UsaConstituents(),
                    new TaiwanStocks()),
            sectorPriceSnapshotService,
            valueTierService,
            new StockIndustryNameResolver(industryInfoRepository, Mockito.mock(StockIndustryOverrideRepository.class)),
            jdbcTemplate,
            protectedSectorService,
            suspendedClassification);

    private final MineSector sector = MineSector.createParent(USER_ID, ClassificationMarket.KOREA, "산업");
    private final StockInfo stock =
            StockInfo.create("005930", "삼성전자", Market.KOSPI, "0", null, 100L, BigDecimal.TEN, false);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(sector, "id", SECTOR_ID);
        var principal = new AuthenticatedUserPrincipal(USER_ID, Role.USER);
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        when(sectorRepository.findByIdAndUserIdAndMarket(SECTOR_ID, USER_ID, ClassificationMarket.KOREA))
                .thenReturn(Optional.of(sector));
        when(stockInfoCacheService.getCache()).thenReturn(Map.of(stock.getStockCode(), stock));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getStockSectors_신규회원에게도_미배정_종목을_반환한다() {
        var response = service.getStockSectors();

        assertThat(response.items()).hasSize(1);
        var item = response.items().get(0);
        assertThat(item.stockCode()).isEqualTo("005930");
        assertThat(item.stockName()).isEqualTo("삼성전자");
        assertThat(item.sectorId()).isNull();
        assertThat(item.sectorName()).isNull();
        assertThat(item.parentSectorName()).isNull();
        Mockito.verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void getStockSectors_배정여부와_무관하게_활성_주권만_반환한다() {
        StockInfo unassigned =
                StockInfo.create("000660", "SK하이닉스", Market.KOSPI, "0", null, 100L, BigDecimal.TEN, false);
        StockInfo inactive = StockInfo.create("999999", "비활성종목", Market.KOSPI, "0", null, 100L, BigDecimal.TEN, false);
        inactive.markInactive();
        StockInfo etf = StockInfo.create("069500", "KODEX 200", Market.KOSPI, "8", null, 100L, BigDecimal.TEN, false);
        when(stockInfoCacheService.getCache())
                .thenReturn(Map.of(
                        stock.getStockCode(), stock,
                        unassigned.getStockCode(), unassigned,
                        inactive.getStockCode(), inactive,
                        etf.getStockCode(), etf));
        when(sectorRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(sector));
        when(stockSectorRepository.findAllByIdUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(
                        MineStockSector.create(USER_ID, ClassificationMarket.KOREA, stock.getStockCode(), SECTOR_ID)));

        var response = service.getStockSectors();

        assertThat(response.items()).extracting("stockCode").containsExactlyInAnyOrder("005930", "000660");
        var assignedItem = response.items().stream()
                .filter(item -> item.stockCode().equals("005930"))
                .findFirst()
                .orElseThrow();
        assertThat(assignedItem.sectorId()).isEqualTo(SECTOR_ID);
        assertThat(assignedItem.sectorName()).isEqualTo("산업");
        var unassignedItem = response.items().stream()
                .filter(item -> item.stockCode().equals("000660"))
                .findFirst()
                .orElseThrow();
        assertThat(unassignedItem.sectorId()).isNull();
        assertThat(unassignedItem.sectorName()).isNull();
    }

    @Test
    void assign_사용자와_종목_키로_배정행을_atomic_upsert한다() {
        service.assign(ClassificationMarket.KOREA, stock.getStockCode(), SECTOR_ID);

        verify(jdbcTemplate)
                .update(
                        contains("INSERT INTO custom_stock_sector"),
                        eq(USER_ID),
                        eq("KOREA"),
                        eq("005930"),
                        eq(SECTOR_ID));
    }

    @Test
    void bulkAssign_유효한_종목만_upsert하고_나머지는_응답에_반환한다() {
        var response = service.bulkAssign(ClassificationMarket.KOREA, List.of("005930", "999999", "005930"), SECTOR_ID);

        assertThat(response.failedStockCodes()).containsExactly("999999");
        assertThat(response.sectorId()).isEqualTo(SECTOR_ID);
        verify(jdbcTemplate)
                .batchUpdate(
                        contains("INSERT INTO custom_stock_sector"),
                        eq(List.of("005930")),
                        eq(1),
                        Mockito.<ParameterizedPreparedStatementSetter<String>>any());
    }

    @Test
    void assign_거래_정지_업종에는_직접_넣을_수_없다() {
        MineSector suspendedSector = MineSector.createParent(USER_ID, ClassificationMarket.KOREA, "거래 정지");
        ReflectionTestUtils.setField(suspendedSector, "id", 77L);
        when(sectorRepository.findByIdAndUserIdAndMarket(77L, USER_ID, ClassificationMarket.KOREA))
                .thenReturn(Optional.of(suspendedSector));

        assertThatThrownBy(() -> service.assign(ClassificationMarket.KOREA, stock.getStockCode(), 77L))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.bulkAssign(ClassificationMarket.KOREA, List.of("005930"), 77L))
                .isInstanceOf(ConflictException.class);

        verify(jdbcTemplate, Mockito.never())
                .update(contains("INSERT INTO custom_stock_sector"), any(), any(), any(), any());
        verify(jdbcTemplate, Mockito.never()).batchUpdate(anyString(), any(List.class), anyInt(), any());
    }

    @Test
    void assign_거래_정지_종목은_다른_업종으로_옮길_수_없다() {
        when(suspendedClassification.findLockedStockCodes(eq(USER_ID), any())).thenReturn(Set.of("005930"));

        assertThatThrownBy(() -> service.assign(ClassificationMarket.KOREA, "005930", SECTOR_ID))
                .isInstanceOf(ConflictException.class);

        verify(jdbcTemplate, Mockito.never())
                .update(contains("INSERT INTO custom_stock_sector"), any(), any(), any(), any());
    }

    @Test
    void bulkAssign_거래_정지_종목은_반영하지_않고_응답에_반환한다() {
        when(suspendedClassification.findLockedStockCodes(eq(USER_ID), any())).thenReturn(Set.of("005930"));

        var response = service.bulkAssign(ClassificationMarket.KOREA, List.of("005930"), SECTOR_ID);

        assertThat(response.failedStockCodes()).containsExactly("005930");
        verify(jdbcTemplate, Mockito.never()).batchUpdate(anyString(), any(List.class), anyInt(), any());
    }

    @Test
    void unassign_그_시장의_내_배정_행만_지우고_수정_시각을_올린다() {
        when(stockSectorRepository.deleteByIdUserIdAndMarketAndIdStockCodeIn(
                        USER_ID, ClassificationMarket.JAPAN, List.of("7203")))
                .thenReturn(1L);

        service.unassign(ClassificationMarket.JAPAN, "7203");

        verify(stockSectorRepository)
                .deleteByIdUserIdAndMarketAndIdStockCodeIn(USER_ID, ClassificationMarket.JAPAN, List.of("7203"));
        verify(sectorRepository).markEdited(USER_ID, ClassificationMarket.JAPAN);
    }

    @Test
    void unassign_지울_배정이_없으면_수정_시각을_바꾸지_않는다() {
        service.unassign(ClassificationMarket.JAPAN, "7203");

        verify(sectorRepository, Mockito.never()).markEdited(any(), any());
    }

    @Test
    void unassign_거래_정지_종목은_분류에서_뺄_수_없다() {
        when(suspendedClassification.findLockedStockCodes(eq(USER_ID), any())).thenReturn(Set.of("005930"));

        assertThatThrownBy(() -> service.unassign(ClassificationMarket.KOREA, "005930"))
                .isInstanceOf(ConflictException.class);

        verify(stockSectorRepository, Mockito.never()).deleteByIdUserIdAndMarketAndIdStockCodeIn(any(), any(), any());
    }

    @Test
    void bulkUnassign_거래_정지_종목은_남기고_나머지만_뺀다() {
        when(suspendedClassification.findLockedStockCodes(eq(USER_ID), any())).thenReturn(Set.of("005930"));

        when(stockSectorRepository.deleteByIdUserIdAndMarketAndIdStockCodeIn(
                        USER_ID, ClassificationMarket.KOREA, List.of("000660")))
                .thenReturn(1L);

        var response = service.bulkUnassign(ClassificationMarket.KOREA, List.of("005930", "000660", "000660"));

        assertThat(response.failedStockCodes()).containsExactly("005930");
        verify(stockSectorRepository)
                .deleteByIdUserIdAndMarketAndIdStockCodeIn(USER_ID, ClassificationMarket.KOREA, List.of("000660"));
        verify(sectorRepository).markEdited(USER_ID, ClassificationMarket.KOREA);
    }

    @Test
    void uploadClassification_거래_정지_줄은_요청을_거절하지_않고_그_종목만_반영하지_않는다() {
        StockInfo other = StockInfo.create("000660", "SK하이닉스", Market.KOSPI, "0", null, 100L, BigDecimal.TEN, false);
        when(stockInfoCacheService.getCache()).thenReturn(Map.of("005930", stock, "000660", other));
        when(sectorRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.KOREA))
                .thenReturn(List.of(sector));
        var request = new ClassificationUploadRequest(List.of(
                new ClassificationUploadRequest.Assignment(List.of("거래 정지"), List.of("005930")),
                new ClassificationUploadRequest.Assignment(List.of("산업"), List.of("000660"))));

        var response = service.uploadClassification(ClassificationMarket.KOREA, request);

        // 거래 정지 줄의 종목은 반영하지 않은 종목으로 돌려주고, 같은 요청의 다른 줄은 정상 적용된다.
        assertThat(response.failedStockCodes()).containsExactly("005930");
        assertThat(response.appliedAssignments()).hasSize(1);
        assertThat(response.appliedAssignments().get(0).stockCodes()).containsExactly("000660");
        assertThat(response.createdSectorCount()).isZero();
    }

    @Test
    void updateAlias_배정이_없어도_사용자_별칭을_upsert한다() {
        service.updateAlias(stock.getStockCode(), "삼전");

        verify(jdbcTemplate).update(contains("INSERT INTO custom_stock_alias"), eq(USER_ID), eq("005930"), eq("삼전"));
    }

    @Test
    void 일본과_미국은_그_시장의_종목만_받고_거래_정지를_보지_않는다() {
        MineSector japan = MineSector.createParent(USER_ID, ClassificationMarket.JAPAN, "자동차");
        ReflectionTestUtils.setField(japan, "id", 90L);
        when(sectorRepository.findByIdAndUserIdAndMarket(90L, USER_ID, ClassificationMarket.JAPAN))
                .thenReturn(Optional.of(japan));

        service.assign(ClassificationMarket.JAPAN, "7203", 90L);

        verify(jdbcTemplate)
                .update(contains("INSERT INTO custom_stock_sector"), eq(USER_ID), eq("JAPAN"), eq("7203"), eq(90L));
        Mockito.verifyNoInteractions(suspendedClassification);
        assertThatThrownBy(() -> service.assign(ClassificationMarket.JAPAN, "005930", 90L))
                .isInstanceOf(NotFoundException.class);
        assertThat(service.bulkAssign(ClassificationMarket.JAPAN, List.of("7203", "AAPL"), 90L)
                        .failedStockCodes())
                .containsExactly("AAPL");
        // 다른 시장의 업종 번호로는 넣을 수 없다.
        assertThatThrownBy(() -> service.assign(ClassificationMarket.USA, "AAPL", 90L))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void 일본_업로드는_그_시장에_없는_보호_업종_이름을_쓰지_못한다() {
        when(sectorRepository.findAllByUserIdAndMarket(USER_ID, ClassificationMarket.JAPAN))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.uploadClassification(
                        ClassificationMarket.JAPAN,
                        new ClassificationUploadRequest(List.of(
                                new ClassificationUploadRequest.Assignment(List.of("거래 정지"), List.of("7203"))))))
                .isInstanceOf(kr.co.marketry.common.exception.BadRequestException.class);
        Mockito.verifyNoInteractions(suspendedClassification);
    }

    @Test
    void 대만_종목은_일본_코드와_겹치지_않게_나라_표시를_붙여_저장하고_읽을_때_뗀다() {
        MineSector taiwan = MineSector.createParent(USER_ID, ClassificationMarket.TAIWAN, "소재");
        ReflectionTestUtils.setField(taiwan, "id", 91L);
        when(sectorRepository.findByIdAndUserIdAndMarket(91L, USER_ID, ClassificationMarket.TAIWAN))
                .thenReturn(Optional.of(taiwan));
        when(stockSectorRepository.findAllByIdUserIdAndMarket(USER_ID, ClassificationMarket.TAIWAN))
                .thenReturn(List.of(MineStockSector.create(USER_ID, ClassificationMarket.TAIWAN, "1605", 91L)));

        service.assign(ClassificationMarket.TAIWAN, "1605", 91L);
        service.unassign(ClassificationMarket.TAIWAN, "1605");
        service.bulkUnassign(ClassificationMarket.TAIWAN, List.of("2330"));

        verify(jdbcTemplate)
                .update(contains("INSERT INTO custom_stock_sector"), eq(USER_ID), eq("TAIWAN"), eq("1605.TW"), eq(91L));
        verify(stockSectorRepository)
                .deleteByIdUserIdAndMarketAndIdStockCodeIn(USER_ID, ClassificationMarket.TAIWAN, List.of("1605.TW"));
        verify(stockSectorRepository)
                .deleteByIdUserIdAndMarketAndIdStockCodeIn(USER_ID, ClassificationMarket.TAIWAN, List.of("2330.TW"));
        assertThat(service.getAssignments(ClassificationMarket.TAIWAN)).containsExactly(Map.entry("1605", 91L));
        assertThat(MineStockSector.create(USER_ID, ClassificationMarket.JAPAN, "1605", 1L)
                        .getId()
                        .getStockCode())
                .isEqualTo("1605");
    }
}
