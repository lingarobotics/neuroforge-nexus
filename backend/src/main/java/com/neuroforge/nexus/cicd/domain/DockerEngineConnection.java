package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.domain.UserAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "docker_engine_connections")
public class DockerEngineConnection {
    public enum ConnectionType {
        REMOTE_TLS, ISOLATED_RUNNER, LOCAL_TCP
    }

    public enum EnvironmentClass {
        LOCAL, DEVELOPMENT, TEST, STAGING, PRODUCTION, OTHER
    }

    public enum EndpointKind {
        WINDOWS_PIPE_GATEWAY, LINUX_SOCKET_GATEWAY, REMOTE_ENGINE, REMOTE_GATEWAY
    }

    public enum MonitoringStatus {
        DISABLED, IDLE, ACTIVE, BACKOFF, INCOMPATIBLE, REAPPROVAL_REQUIRED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public String approvedDestination;

    @Column(nullable = false, unique = true, length = 150)
    public String name;

    @Column(name = "endpoint_url", nullable = false, length = 500)
    public String endpointUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "connection_type", nullable = false, length = 40)
    public ConnectionType connectionType = ConnectionType.REMOTE_TLS;

    @Column(name = "tls_enabled", nullable = false)
    public boolean tlsEnabled = true;

    @Column(name = "encrypted_ca_cert", columnDefinition = "text")
    public String encryptedCaCert;

    @Column(name = "encrypted_client_cert", columnDefinition = "text")
    public String encryptedClientCert;

    @Column(name = "encrypted_client_key", columnDefinition = "text")
    public String encryptedClientKey;

    @Column(name = "private_host", nullable = false)
    public boolean privateHost;

    @Column(name = "host_approved", nullable = false)
    public boolean hostApproved;

    @ManyToOne
    @JoinColumn(name = "host_approved_by")
    public UserAccount hostApprovedBy;

    @Column(name = "host_approved_at")
    public LocalDateTime hostApprovedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    public ConnectionStatus status = ConnectionStatus.PENDING_APPROVAL;

    @Enumerated(EnumType.STRING)
    @Column(name = "last_health_status", nullable = false, length = 40)
    public HealthStatus lastHealthStatus = HealthStatus.UNKNOWN;

    @Column(name = "last_health_message", columnDefinition = "text")
    public String lastHealthMessage;

    @Column(name = "last_health_checked_at")
    public LocalDateTime lastHealthCheckedAt;

    @Column(name = "engine_version", length = 100)
    public String engineVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "environment_class", nullable = false, length = 32)
    public EnvironmentClass environmentClass = EnvironmentClass.OTHER;

    @Enumerated(EnumType.STRING)
    @Column(name = "endpoint_kind", nullable = false, length = 32)
    public EndpointKind endpointKind = EndpointKind.REMOTE_ENGINE;

    @Column(name = "daemon_id", length = 128)
    public String daemonId;

    @Column(name = "api_version", length = 32)
    public String apiVersion;

    @Column(name = "minimum_api_version", length = 32)
    public String minimumApiVersion;

    @Column(name = "negotiated_api_version", length = 32)
    public String negotiatedApiVersion;

    @Column(name = "operating_system", length = 100)
    public String operatingSystem;

    @Column(name = "architecture", length = 64)
    public String architecture;

    @Column(name = "monitoring_enabled", nullable = false)
    public boolean monitoringEnabled = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "monitoring_status", nullable = false, length = 32)
    public MonitoringStatus monitoringStatus = MonitoringStatus.DISABLED;

    @Column(name = "last_successful_health_at")
    public Instant lastSuccessfulHealthAt;

    @Column(name = "last_successful_inventory_at")
    public Instant lastSuccessfulInventoryAt;

    @Column(name = "credential_version", nullable = false)
    public long credentialVersion = 1L;

    @Column(name = "certificate_expires_at")
    public Instant certificateExpiresAt;

    @Column(name = "registration_generation", nullable = false)
    public long registrationGeneration = 1L;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "capabilities_json", columnDefinition = "jsonb")
    public String capabilitiesJson;

    @ManyToOne(optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    public UserAccount createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
