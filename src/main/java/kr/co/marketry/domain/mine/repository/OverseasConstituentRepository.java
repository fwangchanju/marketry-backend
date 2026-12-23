package kr.co.marketry.domain.mine.repository;

import java.util.List;
import kr.co.marketry.domain.mine.entity.OverseasConstituent;
import kr.co.marketry.domain.mine.entity.OverseasConstituentId;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OverseasConstituentRepository extends JpaRepository<OverseasConstituent, OverseasConstituentId> {

    List<OverseasConstituent> findAllByIdMarket(ClassificationMarket market);
}
