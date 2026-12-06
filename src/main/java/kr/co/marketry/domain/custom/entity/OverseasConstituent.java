package kr.co.marketry.domain.custom.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDateTime;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import lombok.AccessLevel;
import lombok.Getter;
import org.springframework.data.domain.Persistable;

/** 일본·미국 지수에서 이미 본 구성 종목. 처음 보는 종목만 "신규 편입" 업종에 넣으려고 기억한다. */
@Table(name = "overseas_constituent")
@Entity
@Getter
public class OverseasConstituent implements Persistable<OverseasConstituentId> {

    @EmbeddedId
    private OverseasConstituentId id;

    @Column(nullable = false, updatable = false)
    private LocalDateTime firstSeenAt;

    // id를 앱이 직접 넣는 엔티티라, 새로 만든 객체만 persist되게 해서 saveAll이 행마다 SELECT하지 않게 한다(CustomStockSector와 같다).
    @Transient
    @Getter(AccessLevel.NONE)
    private boolean newEntity = true;

    protected OverseasConstituent() {}

    public static OverseasConstituent create(ClassificationMarket market, String stockCode) {
        var entity = new OverseasConstituent();
        entity.id = new OverseasConstituentId(market, stockCode);
        entity.firstSeenAt = LocalDateTime.now(Zone.KST.zoneId());
        return entity;
    }

    public String getStockCode() {
        return id.getStockCode();
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.newEntity = false;
    }
}
