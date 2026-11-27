package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
}
