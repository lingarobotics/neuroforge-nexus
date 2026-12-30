package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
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
@Table(name = "cicd_provider_connections")
public class ProviderConnection {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(nullable = false, unique = true, length = 150)
    public String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_type", nullable = false, length = 40)
    public ProviderType providerType;

    @Column(name = "base_url", nullable = false, length = 500)
    public String baseUrl;

    @Column(name = "auth_type", nullable = false, length = 40)
    public String authType;

    @Column(name = "registry_kind", length = 24)
    public String registryKind;

    @Column(name = "registry_namespace", length = 100)
    public String registryNamespace;

    @Column(name = "registry_generation", nullable = false)
    public long registryGeneration = 1;

    @Column(name = "registry_credential_generation", nullable = false)
    public long registryCredentialGeneration = 1;

    @Column(name = "registry_catalog_state", length = 32)
    public String registryCatalogState;

    @Column(name = "registry_last_discovery")
    public java.time.Instant registryLastDiscovery;

    @Column(name = "encrypted_credentials", columnDefinition = "text")
    public String encryptedCredentials;

    @Column(name = "encrypted_webhook_secret", columnDefinition = "text")
    public String encryptedWebhookSecret;

    @Column(name = "username_or_app_id", length = 255)
    public String usernameOrAppId;

    @Column(name = "is_private_host", nullable = false)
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

    @Column(name = "last_health_checked_at")
    public LocalDateTime lastHealthCheckedAt;

    @Column(name = "last_health_message", columnDefinition = "text")
    public String lastHealthMessage;

    @Column(name = "credential_rotated_at")
    public LocalDateTime credentialRotatedAt;

    @ManyToOne(optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    public UserAccount createdBy;

    @ManyToOne
    @JoinColumn(name = "approved_by")
    public UserAccount approvedBy;

    @Column(name = "approved_at")
    public LocalDateTime approvedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
