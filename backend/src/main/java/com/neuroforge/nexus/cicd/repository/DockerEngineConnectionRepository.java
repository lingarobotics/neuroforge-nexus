package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerEngineConnectionRepository extends JpaRepository<DockerEngineConnection, Long> {
    Optional<DockerEngineConnection> findByName(String name);

    List<DockerEngineConnection> findAllByOrderByIdAsc();
}
