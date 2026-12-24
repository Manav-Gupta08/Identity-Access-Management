CREATE TABLE applications (
    id                       uuid         PRIMARY KEY,
    organization_id          uuid         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name                     varchar(120) NOT NULL,
    description              varchar(500),
    type                     varchar(16)  NOT NULL,
    status                   varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    launch_url               varchar(2048),
    -- Audience placed in access tokens; falls back to the client ID when absent.
    audience                 varchar(255),
    assignment_required      boolean      NOT NULL DEFAULT false,
    required_assurance_level smallint     NOT NULL DEFAULT 1,
    allowed_auth_methods     text[]       NOT NULL DEFAULT '{}',
    created_by               uuid,
    created_at               timestamptz  NOT NULL DEFAULT now(),
    updated_at               timestamptz  NOT NULL DEFAULT now(),
    version                  bigint       NOT NULL DEFAULT 0,
    CONSTRAINT applications_id_org_key UNIQUE (id, organization_id),
    CONSTRAINT applications_type_check CHECK (type IN ('WEB', 'SPA', 'NATIVE', 'MACHINE')),
    CONSTRAINT applications_status_check CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT applications_aal_check CHECK (required_assurance_level IN (1, 2))
);
CREATE UNIQUE INDEX applications_org_name_key ON applications (organization_id, lower(name));

CREATE TABLE oauth_clients (
    id                        uuid         PRIMARY KEY,
    organization_id           uuid         NOT NULL,
    application_id            uuid         NOT NULL,
    client_id                 varchar(64)  NOT NULL,
    name                      varchar(120) NOT NULL,
    type                      varchar(16)  NOT NULL,
    auth_method               varchar(32)  NOT NULL,
    secret_hash               varchar(255),
    secret_hint               varchar(8),
    secret_rotated_at         timestamptz,
    grant_types               text[]       NOT NULL,
    scopes                    text[]       NOT NULL,
    redirect_uris             text[]       NOT NULL DEFAULT '{}',
    post_logout_redirect_uris text[]       NOT NULL DEFAULT '{}',
    require_consent           boolean      NOT NULL DEFAULT true,
    access_token_ttl_seconds  integer      NOT NULL DEFAULT 300,
    refresh_token_ttl_seconds integer      NOT NULL DEFAULT 43200,
    status                    varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    last_used_at              timestamptz,
    created_at                timestamptz  NOT NULL DEFAULT now(),
    updated_at                timestamptz  NOT NULL DEFAULT now(),
    version                   bigint       NOT NULL DEFAULT 0,
    CONSTRAINT oauth_clients_client_id_key UNIQUE (client_id),
    CONSTRAINT oauth_clients_id_org_key UNIQUE (id, organization_id),
    CONSTRAINT oauth_clients_application_fk FOREIGN KEY (application_id, organization_id)
        REFERENCES applications (id, organization_id) ON DELETE CASCADE,
    CONSTRAINT oauth_clients_type_check CHECK (type IN ('CONFIDENTIAL', 'PUBLIC')),
    CONSTRAINT oauth_clients_status_check CHECK (status IN ('ACTIVE', 'REVOKED')),
    CONSTRAINT oauth_clients_auth_method_check
        CHECK (auth_method IN ('client_secret_basic', 'client_secret_post', 'none')),
    CONSTRAINT oauth_clients_public_has_no_secret
        CHECK ((type = 'PUBLIC') = (secret_hash IS NULL AND auth_method = 'none')),
    CONSTRAINT oauth_clients_grants_check
        CHECK (grant_types <@ ARRAY ['authorization_code', 'refresh_token', 'client_credentials']),
    CONSTRAINT oauth_clients_access_ttl_check CHECK (access_token_ttl_seconds BETWEEN 60 AND 3600),
    CONSTRAINT oauth_clients_refresh_ttl_check CHECK (refresh_token_ttl_seconds BETWEEN 300 AND 2592000)
);
CREATE INDEX oauth_clients_application_idx ON oauth_clients (application_id);
CREATE INDEX oauth_clients_org_idx ON oauth_clients (organization_id);
