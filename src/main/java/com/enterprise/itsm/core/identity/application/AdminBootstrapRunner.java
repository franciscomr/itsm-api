package com.enterprise.itsm.core.identity.application;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private final Environment environment;
    private final AdminBootstrapService adminBootstrapService;

    public AdminBootstrapRunner(Environment environment, AdminBootstrapService adminBootstrapService) {
        this.environment = environment;
        this.adminBootstrapService = adminBootstrapService;
    }

    @Override
    public void run(ApplicationArguments args) {
        String email = environment.getProperty("ITSM_ADMIN_EMAIL");
        String password = environment.getProperty("ITSM_ADMIN_PASSWORD");
        adminBootstrapService.bootstrapIfNeeded(email, password);
    }
}
