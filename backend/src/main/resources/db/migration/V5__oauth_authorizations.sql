-- One row per grant. Every token column holds a SHA-256 hash, never the token.
CREATE TABLE oauth_authorizations (
    id                      uuid        PRIMARY KEY,
    organization_id         uuid        NOT NULL,
    client_id               uuid        NOT NULL,
    user_id                 uuid REFERENCES users (id) ON DELETE CASCADE,
    session_id              uuid REFERENCES user_sessions (id) ON DELETE SET NULL,
    principal_name          varchar(255) NOT NULL,
    grant_type              varchar(64) NOT NULL,
    scopes                  text[]      NOT NULL DEFAULT '{}',
    assurance_level         smallint,
    auth_methods            text[]      NOT NULL DEFAULT '{}',
    authenticated_at        timestamptz,
    authorization_request   jsonb,
    state_hash              bytea,
    code_hash               bytea,
    code_issued_at          timestamptz,
    code_expires_at         timestamptz,
    code_invalidated        boolean     NOT NULL DEFAULT false,
    access_token_hash       bytea,
    access_token_issued_at  timestamptz,
    access_token_expires_at timestamptz,
    access_token_scopes     text[]      NOT NULL DEFAULT '{}',
    access_token_claims     jsonb,
    access_token_invalidated boolean    NOT NULL DEFAULT false,
    id_token_hash           bytea,
    id_token_issued_at      timestamptz,
    id_token_expires_at     timestamptz,
    id_token_claims         jsonb,
    id_token_invalidated    boolean     NOT NULL DEFAULT false,
    revoked_at              timestamptz,
    revoked_reason          varchar(40),
    expires_at              timestamptz NOT NULL,
    created_at              timestamptz NOT NULL DEFAULT now(),
    updated_at              timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT oauth_authorizations_client_fk FOREIGN KEY (client_id, organization_id)
        REFERENCES oauth_clients (id, organization_id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX oauth_authorizations_state_key ON oauth_authorizations (state_hash) WHERE state_hash IS NOT NULL;
CREATE UNIQUE INDEX oauth_authorizations_code_key ON oauth_authorizations (code_hash) WHERE code_hash IS NOT NULL;
CREATE UNIQUE INDEX oauth_authorizations_access_key ON oauth_authorizations (access_token_hash) WHERE access_token_hash IS NOT NULL;
CREATE UNIQUE INDEX oauth_authorizations_id_token_key ON oauth_authorizations (id_token_hash) WHERE id_token_hash IS NOT NULL;
CREATE INDEX oauth_authorizations_session_idx ON oauth_authorizations (session_id) WHERE revoked_at IS NULL;
CREATE INDEX oauth_authorizations_user_idx ON oauth_authorizations (user_id, client_id) WHERE revoked_at IS NULL;
CREATE INDEX oauth_authorizations_client_idx ON oauth_authorizations (client_id) WHERE revoked_at IS NULL;
CREATE INDEX oauth_authorizations_expiry_idx ON oauth_authorizations (expires_at);

-- Every refresh token ever issued for a grant is kept until the grant expires, so presenting
-- one that was already rotated is recognisable as reuse.
CREATE TABLE refresh_tokens (
    id               uuid        PRIMARY KEY,
    organization_id  uuid        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    authorization_id uuid        NOT NULL REFERENCES oauth_authorizations (id) ON DELETE CASCADE,
    token_hash       bytea       NOT NULL,
    status           varchar(16) NOT NULL DEFAULT 'ACTIVE',
    issued_at        timestamptz NOT NULL,
    expires_at       timestamptz NOT NULL,
    rotated_at       timestamptz,
    CONSTRAINT refresh_tokens_hash_key UNIQUE (token_hash),
    CONSTRAINT refresh_tokens_status_check CHECK (status IN ('ACTIVE', 'ROTATED', 'REVOKED'))
);
CREATE UNIQUE INDEX refresh_tokens_one_active ON refresh_tokens (authorization_id) WHERE status = 'ACTIVE';

CREATE TABLE authorization_consents (
    client_id       uuid        NOT NULL,
    user_id         uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    organization_id uuid        NOT NULL,
    scopes          text[]      NOT NULL,
    granted_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (client_id, user_id),
    CONSTRAINT authorization_consents_client_fk FOREIGN KEY (client_id, organization_id)
        REFERENCES oauth_clients (id, organization_id) ON DELETE CASCADE
);
CREATE INDEX authorization_consents_user_idx ON authorization_consents (user_id);

CREATE TABLE signing_keys (
    kid                    varchar(64) PRIMARY KEY,
    algorithm              varchar(16) NOT NULL,
    public_jwk             jsonb       NOT NULL,
    private_key_ciphertext bytea       NOT NULL,
    created_at             timestamptz NOT NULL DEFAULT now(),
    -- Set when a newer key takes over; the public half stays published until then.
    retires_at             timestamptz
);
