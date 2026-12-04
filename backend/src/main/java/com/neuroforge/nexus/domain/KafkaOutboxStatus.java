package com.neuroforge.nexus.domain;

public enum KafkaOutboxStatus {
    PENDING,
    PROCESSING,
    PUBLISHED,
    FAILED
}
