package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerEngineConnectionRepository extends JpaRepository<DockerEngineConnection, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select e from DockerEngineConnection e where e.id = :id")
    Optional<DockerEngineConnection> lockById(Long id);

    Optional<DockerEngineConnection> findByName(String name);

    List<DockerEngineConnection> findAllByOrderByIdAsc();
}
