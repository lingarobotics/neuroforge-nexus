package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdEnums.WebhookProviderType;
import com.neuroforge.nexus.cicd.domain.CicdWebhookEvent;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CicdWebhookEventRepository extends JpaRepository<CicdWebhookEvent, Long> {
    boolean existsByProviderTypeAndDeliveryId(WebhookProviderType providerType, String deliveryId);
    Optional<CicdWebhookEvent> findByProviderTypeAndDeliveryId(WebhookProviderType providerType, String deliveryId);
    List<CicdWebhookEvent> findTop50ByOrderByReceivedAtDesc();
}
