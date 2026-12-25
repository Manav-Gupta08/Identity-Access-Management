package com.iam.oauth;

import org.springframework.stereotype.Component;

/** The upkeep this module needs from the scheduler. */
@Component
public class OAuthMaintenance {

    private final SigningKeys keys;
    private final GrantStore grants;

    OAuthMaintenance(SigningKeys keys, GrantStore grants) {
        this.keys = keys;
        this.grants = grants;
    }

    public int rotateKeys() {
        return keys.rotateIfDue() ? 1 : 0;
    }

    public int renewEncryption() {
        return keys.renewEncryption();
    }

    public int purgeGrants() {
        return grants.purgeExpired();
    }
}
