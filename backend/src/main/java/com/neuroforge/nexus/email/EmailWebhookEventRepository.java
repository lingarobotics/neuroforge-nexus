package com.neuroforge.nexus.email;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailWebhookEventRepository extends JpaRepository<EmailWebhookEvent, String> {
    @Modifying
    @Query(value = "insert into brevo_webhook_events(event_key, processed_at) values (:eventKey, now()) "
            + "on conflict (event_key) do nothing", nativeQuery = true)
    int insertIfAbsent(@Param("eventKey") String eventKey);
}
