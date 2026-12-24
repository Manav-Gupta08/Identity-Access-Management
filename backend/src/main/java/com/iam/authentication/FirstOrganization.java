package com.iam.authentication;

import com.iam.common.config.IamProperties;
import com.iam.organization.OrganizationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/** Sets up the configured first organization when the installation is still empty. */
@Component
class FirstOrganization implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FirstOrganization.class);

    private final RegistrationService registration;
    private final OrganizationService organizations;
    private final IamProperties.Bootstrap settings;

    FirstOrganization(RegistrationService registration, OrganizationService organizations, IamProperties properties) {
        this.registration = registration;
        this.organizations = organizations;
        this.settings = properties.bootstrap();
    }

    @Override
    public void run(ApplicationArguments arguments) {
        if (settings.ownerEmail().isBlank() || organizations.anyExists()) {
            return;
        }
        try {
            registration.bootstrap(
                    settings.ownerEmail(),
                    settings.ownerName(),
                    settings.organizationName(),
                    settings.organizationSlug());
            log.info("Created the first organization; its owner was sent an activation email");
        } catch (DataIntegrityViolationException ex) {
            log.info("Another instance has created the first organization");
        }
    }
}
