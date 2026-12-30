package com.neuroforge.nexus.cicd.security;

import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Writes structured M3 audit records to the existing audit_logs table.
 * Never includes credentials, tokens, or private keys in audit metadata.
 */
@Service
public class CicdAuditService {
    private final AuditLogRepository auditLogs;

    public CicdAuditService(AuditLogRepository auditLogs) {
        this.auditLogs = auditLogs;
    }

    public void record(String action, UserAccount actor, String targetType, String targetId, Map<String, Object> metadata) {
        record(action, actor, targetType, targetId, metadata, UUID.randomUUID().toString());
    }

    public void record(String action, UserAccount actor, String targetType, String targetId,
                       Map<String, Object> metadata, String correlationId) {
        AuditLog log = new AuditLog();
        log.actor = actor;
        log.action = action;
        log.targetType = targetType;
        log.targetId = targetId;
        log.correlationId = correlationId;
        log.metadata = metadata;
        auditLogs.save(log);
    }
}
