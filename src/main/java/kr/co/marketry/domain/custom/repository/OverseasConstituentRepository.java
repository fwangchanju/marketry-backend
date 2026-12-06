package kr.co.marketry.domain.custom.repository;

import java.util.List;
import kr.co.marketry.domain.custom.entity.OverseasConstituent;
import kr.co.marketry.domain.custom.entity.OverseasConstituentId;
import kr.co.marketry.domain.custom.enums.ClassificationMarket;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OverseasConstituentRepository extends JpaRepository<OverseasConstituent, OverseasConstituentId> {

    List<OverseasConstituent> findAllByIdMarket(ClassificationMarket market);
}
