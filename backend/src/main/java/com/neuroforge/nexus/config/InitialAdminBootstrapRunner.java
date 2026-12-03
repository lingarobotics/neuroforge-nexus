package com.neuroforge.nexus.config;

import com.neuroforge.nexus.service.InitialAdminBootstrapService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "initial.admin.bootstrap-only", havingValue = "true")
public class InitialAdminBootstrapRunner implements ApplicationRunner {
    private final InitialAdminBootstrapService bootstrapService;
    private final ConfigurableApplicationContext applicationContext;

    public InitialAdminBootstrapRunner(
            InitialAdminBootstrapService bootstrapService,
            ConfigurableApplicationContext applicationContext) {
        this.bootstrapService = bootstrapService;
        this.applicationContext = applicationContext;
    }

    @Override
    public void run(ApplicationArguments args) {
        bootstrapService.bootstrapInitialAdmin();
        int exitCode = SpringApplication.exit(applicationContext, () -> 0);
        System.exit(exitCode);
    }
}
