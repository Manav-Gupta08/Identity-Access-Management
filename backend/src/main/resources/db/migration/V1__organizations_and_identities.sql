CREATE TABLE organizations (
    id             uuid         PRIMARY KEY,
    name           varchar(120) NOT NULL,
    slug           varchar(63)  NOT NULL,
    status         varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    -- Bumped whenever roles, permissions, assignments or access policies change.
    -- Cached authorization data is keyed by this value, so it can never be served stale.
    authz_version  bigint       NOT NULL DEFAULT 0,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    updated_at     timestamptz  NOT NULL DEFAULT now(),
    version        bigint       NOT NULL DEFAULT 0,
    CONSTRAINT organizations_slug_key UNIQUE (slug),
    CONSTRAINT organizations_slug_format CHECK (slug ~ '^[a-z0-9]([a-z0-9-]{1,61}[a-z0-9])$'),
    CONSTRAINT organizations_status_check CHECK (status IN ('ACTIVE', 'SUSPENDED'))
);

CREATE TABLE users (
    id                  uuid         PRIMARY KEY,
    email               varchar(254) NOT NULL,
    display_name        varchar(120) NOT NULL,
    status              varchar(24)  NOT NULL DEFAULT 'PENDING_VERIFICATION',
    password_hash       varchar(255),
    password_changed_at timestamptz,
    email_verified_at   timestamptz,
    failed_login_count  integer      NOT NULL DEFAULT 0,
    locked_until        timestamptz,
    last_login_at       timestamptz,
    -- Mirrors whether an active factor exists, so directories never need to read credential tables.
    mfa_enabled         boolean      NOT NULL DEFAULT false,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    updated_at          timestamptz  NOT NULL DEFAULT now(),
    version             bigint       NOT NULL DEFAULT 0,
    CONSTRAINT users_email_key UNIQUE (email),
    CONSTRAINT users_email_normalized CHECK (email = lower(email)),
    CONSTRAINT users_status_check CHECK (status IN ('PENDING_VERIFICATION', 'ACTIVE', 'DISABLED'))
);

CREATE TABLE password_history (
    id            uuid         PRIMARY KEY,
    user_id       uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    password_hash varchar(255) NOT NULL,
    created_at    timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX password_history_user_idx ON password_history (user_id, created_at DESC);

CREATE TABLE organization_memberships (
    id                       uuid        PRIMARY KEY,
    organization_id          uuid        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    user_id                  uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status                   varchar(16) NOT NULL DEFAULT 'ACTIVE',
    job_title                varchar(120),
    department               varchar(120),
    attributes               jsonb       NOT NULL DEFAULT '{}',
    password_change_required boolean     NOT NULL DEFAULT false,
    last_login_at            timestamptz,
    created_at               timestamptz NOT NULL DEFAULT now(),
    updated_at               timestamptz NOT NULL DEFAULT now(),
    version                  bigint      NOT NULL DEFAULT 0,
    CONSTRAINT memberships_org_user_key UNIQUE (organization_id, user_id),
    -- Lets child tables reference (id, organization_id) so an assignment can never cross tenants.
    CONSTRAINT memberships_id_org_key UNIQUE (id, organization_id),
    CONSTRAINT memberships_status_check CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DEACTIVATED'))
);
CREATE INDEX memberships_user_idx ON organization_memberships (user_id);
CREATE INDEX memberships_org_status_idx ON organization_memberships (organization_id, status);

CREATE TABLE email_verification_tokens (
    id          uuid         PRIMARY KEY,
    user_id     uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    email       varchar(254) NOT NULL,
    token_hash  bytea        NOT NULL,
    expires_at  timestamptz  NOT NULL,
    consumed_at timestamptz,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT email_verification_tokens_hash_key UNIQUE (token_hash)
);
CREATE INDEX email_verification_tokens_user_idx ON email_verification_tokens (user_id);

CREATE TABLE password_reset_tokens (
    id          uuid        PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    purpose     varchar(16) NOT NULL,
    token_hash  bytea       NOT NULL,
    expires_at  timestamptz NOT NULL,
    consumed_at timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT password_reset_tokens_hash_key UNIQUE (token_hash),
    CONSTRAINT password_reset_tokens_purpose_check CHECK (purpose IN ('RESET', 'ACTIVATION'))
);
CREATE INDEX password_reset_tokens_user_idx ON password_reset_tokens (user_id);
