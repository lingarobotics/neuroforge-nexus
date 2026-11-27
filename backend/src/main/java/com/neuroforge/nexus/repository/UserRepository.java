package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<UserAccount, Long> {
    Optional<UserAccount> findByKeycloakSubject(String keycloakSubject);

    Optional<UserAccount> findByEmailIgnoreCase(String email);

    Optional<UserAccount> findByUserId(String userId);

    boolean existsByRole(AppRole role);

    List<UserAccount> findAllByOrderByIdAsc();

    List<UserAccount> findAllByEmploymentStatusOrderByIdAsc(EmploymentStatus employmentStatus);
}
