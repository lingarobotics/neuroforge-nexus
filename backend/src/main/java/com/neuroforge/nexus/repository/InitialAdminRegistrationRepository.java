package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.InitialAdminRegistration;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface InitialAdminRegistrationRepository extends JpaRepository<InitialAdminRegistration, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select registration from InitialAdminRegistration registration where registration.id = 1")
    Optional<InitialAdminRegistration> lockSingleton();
}
