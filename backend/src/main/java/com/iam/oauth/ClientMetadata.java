package com.iam.oauth;

import java.util.UUID;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

/** Our own facts about a client, carried inside Spring's client settings. */
final class ClientMetadata {

    static final String ORGANIZATION = "iam.client.organization-id";
    static final String APPLICATION = "iam.client.application-id";
    static final String AUDIENCE = "iam.client.audience";

    private ClientMetadata() {}

    static UUID organizationId(RegisteredClient client) {
        return client.getClientSettings().getSetting(ORGANIZATION);
    }

    static UUID applicationId(RegisteredClient client) {
        return client.getClientSettings().getSetting(APPLICATION);
    }

    static String audience(RegisteredClient client) {
        return client.getClientSettings().getSetting(AUDIENCE);
    }
}
