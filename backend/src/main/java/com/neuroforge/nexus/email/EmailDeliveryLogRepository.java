package com.neuroforge.nexus.email;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailDeliveryLogRepository extends JpaRepository<EmailDeliveryLog, Long> {
    Optional<EmailDeliveryLog> findTopByRecipientUserIdOrderByIdDesc(Long recipientUserId);

    Optional<EmailDeliveryLog> findTopByRecipientUserIdAndEmailTypeInAndDeliveryStatusOrderByIdDesc(
            Long recipientUserId, List<EmailType> emailTypes, EmailDeliveryStatus deliveryStatus);

    List<EmailDeliveryLog> findAllByRecipientUserIdOrderByIdDesc(Long recipientUserId);

    Optional<EmailDeliveryLog> findByEventKey(String eventKey);

    List<EmailDeliveryLog> findTop20ByDeliveryStatusAndEmailTypeInOrderByCreatedAtAsc(
            EmailDeliveryStatus deliveryStatus, List<EmailType> emailTypes);

    @Modifying
    @Query("update EmailDeliveryLog log set log.deliveryStatus = :pending, log.failureReason = null "
            + "where log.deliveryStatus = :failed and log.emailType in :types "
            + "and log.attempts < log.maxAttempts and log.updatedAt < :updatedAt")
    int retryEligibleFailures(
            @Param("failed") EmailDeliveryStatus failed,
            @Param("pending") EmailDeliveryStatus pending,
            @Param("types") List<EmailType> types,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Modifying
    @Query("update EmailDeliveryLog log set log.deliveryStatus = :processing, log.lockedAt = CURRENT_TIMESTAMP "
            + ", log.attempts = log.attempts + 1, log.lastAttemptAt = CURRENT_TIMESTAMP "
            + "where log.id = :id and log.deliveryStatus = :pending")
    int claimPending(@Param("id") Long id,
            @Param("pending") EmailDeliveryStatus pending,
            @Param("processing") EmailDeliveryStatus processing);

    Optional<EmailDeliveryLog> findByProviderMessageId(String providerMessageId);

    @Modifying
    @Query("update EmailDeliveryLog log set log.deliveryStatus = :pending, log.lockedAt = null "
            + "where log.deliveryStatus = :processing and log.lockedAt < :staleAt")
    int releaseStaleClaims(
            @Param("processing") EmailDeliveryStatus processing,
            @Param("pending") EmailDeliveryStatus pending,
            @Param("staleAt") LocalDateTime staleAt);
}
