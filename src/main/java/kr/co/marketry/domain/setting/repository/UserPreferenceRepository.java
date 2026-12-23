package kr.co.marketry.domain.setting.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import kr.co.marketry.domain.setting.entity.UserPreference;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserPreferenceRepository extends JpaRepository<UserPreference, Long> {

    /** 읽고 고쳐 쓰는 동안 같은 회원의 다른 저장을 기다리게 한다. 두 기기가 동시에 다른 항목을 바꿔도 둘 다 남는다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<UserPreference> findWithLockByUserId(Long userId);

    /** 회원 탈퇴 — 한 회원의 개인 설정을 지운다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from UserPreference e where e.userId = :userId")
    void deleteAllOfUser(@Param("userId") Long userId);
}
