package kr.co.marketry.domain.custom.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.io.Serializable;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor
@AllArgsConstructor
public class OverseasConstituentId implements Serializable {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ClassificationMarket market;

    @Column(name = "stock_code", nullable = false, length = 20)
    private String stockCode;
}
