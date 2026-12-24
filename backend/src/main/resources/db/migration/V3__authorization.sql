CREATE TABLE permissions (
    id              uuid         PRIMARY KEY,
    -- Both NULL for the built-in catalogue; both set for permissions an application defines.
    organization_id uuid,
    application_id  uuid,
    key             varchar(100) NOT NULL,
    description     varchar(255) NOT NULL,
    category        varchar(40)  NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT permissions_key_format CHECK (key ~ '^[a-z][a-z0-9_-]*(\.[a-z0-9_-]+)+$'),
    CONSTRAINT permissions_scope_check CHECK ((organization_id IS NULL) = (application_id IS NULL)),
    CONSTRAINT permissions_application_fk FOREIGN KEY (application_id, organization_id)
        REFERENCES applications (id, organization_id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX permissions_system_key ON permissions (key) WHERE application_id IS NULL;
CREATE UNIQUE INDEX permissions_application_key ON permissions (application_id, key) WHERE application_id IS NOT NULL;

CREATE TABLE roles (
    id              uuid         PRIMARY KEY,
    -- NULL for built-in roles, which every organization shares and none can modify.
    organization_id uuid REFERENCES organizations (id) ON DELETE CASCADE,
    application_id  uuid,
    parent_role_id  uuid REFERENCES roles (id) ON DELETE RESTRICT,
    key             varchar(64)  NOT NULL,
    name            varchar(120) NOT NULL,
    description     varchar(500),
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    version         bigint       NOT NULL DEFAULT 0,
    CONSTRAINT roles_key_format CHECK (key ~ '^[A-Z][A-Z0-9_]*$'),
    -- Ownership is recognised by key, so an organization must not be able to define its own OWNER role.
    CONSTRAINT roles_reserved_keys CHECK (organization_id IS NULL OR application_id IS NOT NULL
        OR key NOT IN ('OWNER', 'ADMIN', 'SECURITY_ANALYST', 'MEMBER', 'VIEWER')),
    CONSTRAINT roles_not_own_parent CHECK (parent_role_id IS NULL OR parent_role_id <> id),
    CONSTRAINT roles_application_fk FOREIGN KEY (application_id, organization_id)
        REFERENCES applications (id, organization_id) ON DELETE CASCADE,
    CONSTRAINT roles_application_needs_org CHECK (application_id IS NULL OR organization_id IS NOT NULL)
);
CREATE UNIQUE INDEX roles_system_key ON roles (key) WHERE organization_id IS NULL;
CREATE UNIQUE INDEX roles_org_key ON roles (organization_id, key) WHERE application_id IS NULL;
CREATE UNIQUE INDEX roles_application_key ON roles (application_id, key) WHERE application_id IS NOT NULL;
CREATE INDEX roles_parent_idx ON roles (parent_role_id);

CREATE TABLE role_permissions (
    role_id       uuid NOT NULL REFERENCES roles (id) ON DELETE CASCADE,
    permission_id uuid NOT NULL REFERENCES permissions (id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);
CREATE INDEX role_permissions_permission_idx ON role_permissions (permission_id);

CREATE TABLE user_roles (
    membership_id   uuid        NOT NULL,
    role_id         uuid        NOT NULL REFERENCES roles (id) ON DELETE CASCADE,
    organization_id uuid        NOT NULL,
    granted_by      uuid,
    granted_at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (membership_id, role_id),
    CONSTRAINT user_roles_membership_fk FOREIGN KEY (membership_id, organization_id)
        REFERENCES organization_memberships (id, organization_id) ON DELETE CASCADE
);
CREATE INDEX user_roles_role_idx ON user_roles (role_id, organization_id);

CREATE TABLE invitations (
    id              uuid         PRIMARY KEY,
    organization_id uuid         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    email           varchar(254) NOT NULL,
    token_hash      bytea        NOT NULL,
    status          varchar(16)  NOT NULL DEFAULT 'PENDING',
    invited_by      uuid REFERENCES users (id) ON DELETE SET NULL,
    expires_at      timestamptz  NOT NULL,
    accepted_at     timestamptz,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    version         bigint       NOT NULL DEFAULT 0,
    CONSTRAINT invitations_token_key UNIQUE (token_hash),
    CONSTRAINT invitations_email_normalized CHECK (email = lower(email)),
    CONSTRAINT invitations_status_check CHECK (status IN ('PENDING', 'ACCEPTED', 'REVOKED'))
);
CREATE UNIQUE INDEX invitations_pending_key ON invitations (organization_id, email) WHERE status = 'PENDING';

CREATE TABLE invitation_roles (
    invitation_id uuid NOT NULL REFERENCES invitations (id) ON DELETE CASCADE,
    role_id       uuid NOT NULL REFERENCES roles (id) ON DELETE CASCADE,
    PRIMARY KEY (invitation_id, role_id)
);

CREATE TABLE access_policies (
    id              uuid         PRIMARY KEY,
    organization_id uuid         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    -- NULL applies the policy to every application and management action in the organization.
    application_id  uuid,
    name            varchar(120) NOT NULL,
    description     varchar(500),
    effect          varchar(8)   NOT NULL,
    actions         text[]       NOT NULL,
    conditions      jsonb        NOT NULL,
    enabled         boolean      NOT NULL DEFAULT true,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    version         bigint       NOT NULL DEFAULT 0,
    CONSTRAINT access_policies_effect_check CHECK (effect IN ('ALLOW', 'DENY')),
    CONSTRAINT access_policies_actions_check CHECK (cardinality(actions) > 0),
    CONSTRAINT access_policies_application_fk FOREIGN KEY (application_id, organization_id)
        REFERENCES applications (id, organization_id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX access_policies_org_name_key ON access_policies (organization_id, lower(name));

INSERT INTO permissions (id, key, description, category)
SELECT gen_random_uuid(), p.key, p.description, p.category
FROM (VALUES
    ('organization.read',    'View organization details',                       'Organization'),
    ('organization.update',  'Change organization details',                     'Organization'),
    ('users.read',           'View members and their access',                   'Users'),
    ('users.create',         'Create members directly',                         'Users'),
    ('users.invite',         'Invite people to the organization',               'Users'),
    ('users.update',         'Edit member details and trigger password resets', 'Users'),
    ('users.disable',        'Suspend, deactivate, reactivate and remove members', 'Users'),
    ('roles.read',           'View roles and their permissions',                'Roles'),
    ('roles.manage',         'Create, edit and delete roles',                   'Roles'),
    ('roles.assign',         'Assign roles to members',                         'Roles'),
    ('applications.read',    'View applications and OAuth clients',             'Applications'),
    ('applications.create',  'Register applications',                           'Applications'),
    ('applications.manage',  'Change applications, OAuth clients and secrets',  'Applications'),
    ('sessions.read',        'View sessions of any member',                     'Sessions'),
    ('sessions.revoke',      'Revoke sessions of any member',                   'Sessions'),
    ('audit.read',           'View audit and authentication events',            'Audit'),
    ('audit.export',         'Export audit and authentication events',          'Audit'),
    ('policies.read',        'View security and access policies',               'Policies'),
    ('policies.manage',      'Change security and access policies',             'Policies')
) AS p (key, description, category);

INSERT INTO roles (id, key, name, description)
SELECT gen_random_uuid(), r.key, r.name, r.description
FROM (VALUES
    ('OWNER',            'Owner',            'Full control, including granting and removing ownership'),
    ('ADMIN',            'Administrator',    'Manages members, applications, roles and policies'),
    ('SECURITY_ANALYST', 'Security analyst', 'Investigates activity and revokes sessions'),
    ('MEMBER',           'Member',           'Signs in and uses assigned applications'),
    ('VIEWER',           'Viewer',           'Read-only access to the organization')
) AS r (key, name, description);

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON
       r.key IN ('OWNER', 'ADMIN')
    OR (r.key = 'SECURITY_ANALYST' AND p.key IN (
        'organization.read', 'users.read', 'roles.read', 'applications.read', 'sessions.read',
        'sessions.revoke', 'audit.read', 'audit.export', 'policies.read'))
    OR (r.key = 'VIEWER' AND p.key IN (
        'organization.read', 'users.read', 'roles.read', 'applications.read'))
WHERE r.organization_id IS NULL;
