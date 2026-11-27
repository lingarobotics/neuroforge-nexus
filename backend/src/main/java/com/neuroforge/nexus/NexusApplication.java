package com.neuroforge.nexus;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * NeuroForge Nexus Backend - Milestone 1
 *
 * Identity, User Management & Project Management service.
 *
 * Phase 2: Infrastructure foundation - project skeleton only.
 * Business features implemented in Phase 5.
 */
@SpringBootApplication
@EnableScheduling
public class NexusApplication {

    public static void main(String[] args) {
        SpringApplication.run(NexusApplication.class, args);
    }
}