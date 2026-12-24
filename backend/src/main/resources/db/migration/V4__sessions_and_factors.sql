CREATE TABLE user_sessions (
    id                   uuid        PRIMARY KEY,
    user_id              uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    organization_id      uuid        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    membership_id        uuid        NOT NULL REFERENCES organization_memberships (id) ON DELETE CASCADE,
    -- SHA-256 of the random session token; the token itself exists only in the user's cookie.
    token_hash           bytea       NOT NULL,
    assurance_level      smallint    NOT NULL,
    auth_methods         text[]      NOT NULL,
    -- Non-empty while the user still has to enrol a factor or change the password.
    required_actions     text[]      NOT NULL DEFAULT '{}',
    authenticated_at     timestamptz NOT NULL,
    -- Last time the user proved possession of a credential; drives step-up checks.
    reauthenticated_at   timestamptz NOT NULL,
    last_active_at       timestamptz NOT NULL,
    idle_timeout_seconds integer     NOT NULL,
    expires_at           timestamptz NOT NULL,
    ip_address           inet,
    user_agent           varchar(512),
    browser              varchar(64),
    operating_system     varchar(64),
    revoked_at           timestamptz,
    revoked_reason       varchar(40),
    revoked_by           uuid,
    created_at           timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT user_sessions_token_key UNIQUE (token_hash),
    CONSTRAINT user_sessions_aal_check CHECK (assurance_level IN (1, 2))
);
CREATE INDEX user_sessions_active_user_idx ON user_sessions (user_id, last_active_at DESC) WHERE revoked_at IS NULL;
CREATE INDEX user_sessions_active_org_idx ON user_sessions (organization_id, last_active_at DESC) WHERE revoked_at IS NULL;
CREATE INDEX user_sessions_expiry_idx ON user_sessions (expires_at);

CREATE TABLE mfa_methods (
    id                uuid         PRIMARY KEY,
    user_id           uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type              varchar(16)  NOT NULL,
    label             varchar(80)  NOT NULL,
    status            varchar(16)  NOT NULL DEFAULT 'PENDING',
    -- AES-256-GCM ciphertext bound to the user ID.
    secret_ciphertext bytea        NOT NULL,
    -- Highest time step accepted so far; rejects replays of a code inside its validity window.
    last_used_step    bigint,
    activated_at      timestamptz,
    last_used_at      timestamptz,
    created_at        timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT mfa_methods_type_check CHECK (type IN ('TOTP')),
    CONSTRAINT mfa_methods_status_check CHECK (status IN ('PENDING', 'ACTIVE'))
);
CREATE UNIQUE INDEX mfa_methods_user_type_key ON mfa_methods (user_id, type, status);

CREATE TABLE webauthn_credentials (
    id                 uuid        PRIMARY KEY,
    user_id            uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    credential_id      bytea       NOT NULL,
    public_key         bytea       NOT NULL,
    signature_count    bigint      NOT NULL,
    uv_initialized     boolean     NOT NULL,
    transports         text[]      NOT NULL DEFAULT '{}',
    backup_eligible    boolean     NOT NULL,
    backup_state       boolean     NOT NULL,
    attestation_object bytea,
    client_data_json   bytea,
    label              varchar(80) NOT NULL,
    created_at         timestamptz NOT NULL DEFAULT now(),
    last_used_at       timestamptz,
    CONSTRAINT webauthn_credentials_credential_key UNIQUE (credential_id)
);
CREATE INDEX webauthn_credentials_user_idx ON webauthn_credentials (user_id);

CREATE TABLE recovery_codes (
    id         uuid        PRIMARY KEY,
    user_id    uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    code_hash  bytea       NOT NULL,
    used_at    timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT recovery_codes_user_code_key UNIQUE (user_id, code_hash)
);

CREATE TABLE security_policies (
    organization_id             uuid        PRIMARY KEY REFERENCES organizations (id) ON DELETE CASCADE,
    password_min_length         smallint    NOT NULL DEFAULT 12,
    password_history_count      smallint    NOT NULL DEFAULT 5,
    password_max_age_days       integer,
    password_blocklist          text[]      NOT NULL DEFAULT '{}',
    mfa_requirement             varchar(16) NOT NULL DEFAULT 'OPTIONAL',
    allowed_auth_methods        text[]      NOT NULL DEFAULT '{PASSWORD,PASSKEY}',
    session_lifetime_minutes    integer     NOT NULL DEFAULT 720,
    idle_timeout_minutes        integer     NOT NULL DEFAULT 60,
    max_failed_logins           smallint    NOT NULL DEFAULT 5,
    lockout_minutes             integer     NOT NULL DEFAULT 15,
    step_up_window_minutes      integer     NOT NULL DEFAULT 10,
    allowed_scopes              text[]      NOT NULL DEFAULT '{openid,profile,email,roles,offline_access}',
    self_registration_enabled   boolean     NOT NULL DEFAULT false,
    allowed_email_domains       text[]      NOT NULL DEFAULT '{}',
    invitation_expiry_hours     integer     NOT NULL DEFAULT 72,
    inactive_user_suspend_days  integer,
    audit_retention_days        integer     NOT NULL DEFAULT 365,
    updated_at                  timestamptz NOT NULL DEFAULT now(),
    version                     bigint      NOT NULL DEFAULT 0,
    CONSTRAINT security_policies_min_length CHECK (password_min_length BETWEEN 8 AND 64),
    CONSTRAINT security_policies_history CHECK (password_history_count BETWEEN 0 AND 24),
    CONSTRAINT security_policies_max_age CHECK (password_max_age_days IS NULL OR password_max_age_days BETWEEN 30 AND 730),
    CONSTRAINT security_policies_mfa CHECK (mfa_requirement IN ('OPTIONAL', 'ADMINISTRATORS', 'EVERYONE')),
    CONSTRAINT security_policies_methods CHECK (cardinality(allowed_auth_methods) > 0
        AND allowed_auth_methods <@ ARRAY ['PASSWORD', 'PASSKEY']),
    CONSTRAINT security_policies_lifetime CHECK (session_lifetime_minutes BETWEEN 15 AND 43200),
    CONSTRAINT security_policies_idle CHECK (idle_timeout_minutes BETWEEN 5 AND session_lifetime_minutes),
    CONSTRAINT security_policies_failed CHECK (max_failed_logins BETWEEN 3 AND 20),
    CONSTRAINT security_policies_lockout CHECK (lockout_minutes BETWEEN 1 AND 1440),
    CONSTRAINT security_policies_step_up CHECK (step_up_window_minutes BETWEEN 1 AND 60),
    CONSTRAINT security_policies_invitation CHECK (invitation_expiry_hours BETWEEN 1 AND 720),
    CONSTRAINT security_policies_inactive CHECK (inactive_user_suspend_days IS NULL OR inactive_user_suspend_days BETWEEN 14 AND 730),
    CONSTRAINT security_policies_retention CHECK (audit_retention_days BETWEEN 30 AND 3650)
);
