package kr.co.marketry.domain.custom.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import kr.co.marketry.domain.custom.entity.OverseasConstituent;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import kr.co.marketry.domain.custom.repository.OverseasConstituentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;

class NewInclusionAssignmentServiceTest {

    private final ClassifiableStocks classifiableStocks = Mockito.mock(ClassifiableStocks.class);
    private final OverseasConstituentRepository repository = Mockito.mock(OverseasConstituentRepository.class);
    private final JdbcTemplate jdbcTemplate = Mockito.mock(JdbcTemplate.class);
    private final NewInclusionAssignmentService service =
            new NewInclusionAssignmentService(classifiableStocks, repository, jdbcTemplate);

    @BeforeEach
    void emptyUsa() {
        when(classifiableStocks.constituentCodes(ClassificationMarket.USA)).thenReturn(Set.of());
        when(repository.findAllByIdMarket(ClassificationMarket.USA)).thenReturn(List.of());
    }

    @Test
    void assignForAllUsers_처음이면_지금_목록을_기록만_하고_배정하지_않는다() {
        when(classifiableStocks.constituentCodes(ClassificationMarket.JAPAN)).thenReturn(Set.of("7203", "6758"));
        when(repository.findAllByIdMarket(ClassificationMarket.JAPAN)).thenReturn(List.of());

        assertThat(service.assignForAllUsers()).isZero();

        verify(repository).saveAll(Mockito.<List<OverseasConstituent>>argThat(rows -> rows.size() == 2));
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
        verify(jdbcTemplate, never()).update(anyString(), any(PreparedStatementSetter.class));
    }

    @Test
    void assignForAllUsers_처음_보는_종목만_기록하고_신규_편입에_넣는다() {
        when(classifiableStocks.constituentCodes(ClassificationMarket.JAPAN)).thenReturn(Set.of("7203", "6758"));
        when(repository.findAllByIdMarket(ClassificationMarket.JAPAN))
                .thenReturn(List.of(OverseasConstituent.create(ClassificationMarket.JAPAN, "7203")));

        service.assignForAllUsers();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OverseasConstituent>> saved = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(saved.capture());
        assertThat(saved.getValue())
                .extracting(OverseasConstituent::getStockCode)
                .containsExactly("6758");
        verify(jdbcTemplate).update(contains("INSERT INTO custom_sector"), any(Object[].class));
        verify(jdbcTemplate).update(contains("INSERT INTO custom_stock_sector"), any(PreparedStatementSetter.class));
    }

    @Test
    void assignForAllUsers_빠진_종목은_기록에서_지운다() {
        OverseasConstituent kept = OverseasConstituent.create(ClassificationMarket.JAPAN, "7203");
        OverseasConstituent removed = OverseasConstituent.create(ClassificationMarket.JAPAN, "9999");
        when(classifiableStocks.constituentCodes(ClassificationMarket.JAPAN)).thenReturn(Set.of("7203"));
        when(repository.findAllByIdMarket(ClassificationMarket.JAPAN)).thenReturn(List.of(kept, removed));

        assertThat(service.assignForAllUsers()).isZero();

        verify(repository).deleteAll(List.of(removed));
        verify(repository, never()).saveAll(any());
    }
}
