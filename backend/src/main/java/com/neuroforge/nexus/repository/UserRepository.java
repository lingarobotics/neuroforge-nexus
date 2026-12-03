
package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<UserAccount, Long> {

    Optional<UserAccount> findByKeycloakSubject(String keycloakSubject);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from UserAccount user where user.keycloakSubject = :subject")
    Optional<UserAccount> findByKeycloakSubjectForUpdate(@Param("subject") String subject);

    Optional<UserAccount> findByEmailIgnoreCase(String email);

    Optional<UserAccount> findByUserId(String userId);

    boolean existsByRole(AppRole role);

    Optional<UserAccount> findFirstByRoleOrderByIdAsc(AppRole role);

    long countByRoleAndEmploymentStatusNot(AppRole role, EmploymentStatus employmentStatus);

    List<UserAccount> findAllByOrderByIdAsc();

    List<UserAccount> findAllByEmploymentStatusNotOrderByIdAsc(EmploymentStatus employmentStatus);

    List<UserAccount> findAllByEmploymentStatusOrderByIdAsc(EmploymentStatus employmentStatus);

    List<UserAccount> findAllByEmploymentStatusAndExpectedLastWorkingDateLessThanEqualOrderByExpectedLastWorkingDateAsc(
            EmploymentStatus employmentStatus, LocalDate expectedLastWorkingDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from UserAccount user where user.userId = :userId")
    Optional<UserAccount> findByUserIdForUpdate(@Param("userId") String userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from UserAccount user where user.id = :id")
    Optional<UserAccount> findByIdForUpdate(@Param("id") Long id);
}
