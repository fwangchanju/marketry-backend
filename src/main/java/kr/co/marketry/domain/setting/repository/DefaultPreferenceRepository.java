package kr.co.marketry.domain.setting.repository;

import kr.co.marketry.domain.setting.entity.DefaultPreference;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DefaultPreferenceRepository extends JpaRepository<DefaultPreference, Long> {}
