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
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "docker_engine_connections")
public class DockerEngineConnection {
    public enum ConnectionType {
        REMOTE_TLS, ISOLATED_RUNNER, LOCAL_TCP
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
