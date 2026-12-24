-- Tenant isolation, second layer. Services already filter by organization; these policies make
-- a query that forgets to do so return nothing instead of another tenant's rows.
--
-- Each transaction sets app.organization_id, app.user_id and app.system. With none of them set,
-- no tenant row is visible. The scalar sub-selects let the planner evaluate each setting once
-- per statement rather than once per row.

CREATE FUNCTION current_organization_id() RETURNS uuid
    LANGUAGE sql STABLE PARALLEL SAFE AS
$$ SELECT nullif(current_setting('app.organization_id', true), '')::uuid $$;

CREATE FUNCTION current_app_user_id() RETURNS uuid
    LANGUAGE sql STABLE PARALLEL SAFE AS
$$ SELECT nullif(current_setting('app.user_id', true), '')::uuid $$;

CREATE FUNCTION is_system_scope() RETURNS boolean
    LANGUAGE sql STABLE PARALLEL SAFE AS
$$ SELECT coalesce(current_setting('app.system', true), '') = 'on' $$;

-- Tables whose rows belong to exactly one organization.
DO
$$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY [
        'applications', 'oauth_clients', 'user_roles', 'invitations', 'access_policies',
        'security_policies', 'oauth_authorizations', 'refresh_tokens', 'audit_events', 'authentication_events'
    ] LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I USING ((SELECT is_system_scope()) OR organization_id = (SELECT current_organization_id()))',
            t);
    END LOOP;
END
$$;

ALTER TABLE organizations ENABLE ROW LEVEL SECURITY;
ALTER TABLE organizations FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON organizations
    USING ((SELECT is_system_scope()) OR id = (SELECT current_organization_id()));

-- A user can see their own memberships, sessions and consents in every organization.
ALTER TABLE organization_memberships ENABLE ROW LEVEL SECURITY;
ALTER TABLE organization_memberships FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON organization_memberships
    USING ((SELECT is_system_scope()) OR organization_id = (SELECT current_organization_id()));
CREATE POLICY own_rows ON organization_memberships FOR SELECT
    USING (user_id = (SELECT current_app_user_id()));

ALTER TABLE user_sessions ENABLE ROW LEVEL SECURITY;
ALTER TABLE user_sessions FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON user_sessions
    USING ((SELECT is_system_scope()) OR organization_id = (SELECT current_organization_id())
        OR user_id = (SELECT current_app_user_id()));

ALTER TABLE authorization_consents ENABLE ROW LEVEL SECURITY;
ALTER TABLE authorization_consents FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON authorization_consents
    USING ((SELECT is_system_scope()) OR organization_id = (SELECT current_organization_id())
        OR user_id = (SELECT current_app_user_id()));

-- Built-in roles and permissions are readable everywhere and writable by nobody at runtime.
ALTER TABLE roles ENABLE ROW LEVEL SECURITY;
ALTER TABLE roles FORCE ROW LEVEL SECURITY;
CREATE POLICY read_visible ON roles FOR SELECT
    USING (organization_id IS NULL OR (SELECT is_system_scope()) OR organization_id = (SELECT current_organization_id()));
CREATE POLICY write_own ON roles
    USING (organization_id = (SELECT current_organization_id()))
    WITH CHECK (organization_id = (SELECT current_organization_id()));

ALTER TABLE permissions ENABLE ROW LEVEL SECURITY;
ALTER TABLE permissions FORCE ROW LEVEL SECURITY;
CREATE POLICY read_visible ON permissions FOR SELECT
    USING (organization_id IS NULL OR (SELECT is_system_scope()) OR organization_id = (SELECT current_organization_id()));
CREATE POLICY write_own ON permissions
    USING (organization_id = (SELECT current_organization_id()))
    WITH CHECK (organization_id = (SELECT current_organization_id()));

-- Child tables inherit the visibility of their parent row.
ALTER TABLE role_permissions ENABLE ROW LEVEL SECURITY;
ALTER TABLE role_permissions FORCE ROW LEVEL SECURITY;
CREATE POLICY read_visible ON role_permissions FOR SELECT
    USING (EXISTS (SELECT 1 FROM roles r WHERE r.id = role_id));
CREATE POLICY write_own ON role_permissions
    USING (EXISTS (SELECT 1 FROM roles r WHERE r.id = role_id AND r.organization_id = (SELECT current_organization_id())))
    WITH CHECK (EXISTS (SELECT 1 FROM roles r WHERE r.id = role_id AND r.organization_id = (SELECT current_organization_id())));

ALTER TABLE invitation_roles ENABLE ROW LEVEL SECURITY;
ALTER TABLE invitation_roles FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON invitation_roles
    USING (EXISTS (SELECT 1 FROM invitations i WHERE i.id = invitation_id));

-- Accounts are global. An organization sees an account only through a membership.
ALTER TABLE users ENABLE ROW LEVEL SECURITY;
ALTER TABLE users FORCE ROW LEVEL SECURITY;
CREATE POLICY visible_accounts ON users
    USING ((SELECT is_system_scope())
        OR id = (SELECT current_app_user_id())
        OR EXISTS (SELECT 1 FROM organization_memberships m
                   WHERE m.user_id = users.id AND m.organization_id = (SELECT current_organization_id())));

-- Credentials are visible only to their owner and to authentication code in system scope.
DO
$$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY [
        'password_history', 'email_verification_tokens', 'password_reset_tokens',
        'mfa_methods', 'webauthn_credentials', 'recovery_codes'
    ] LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY owner_only ON %I USING ((SELECT is_system_scope()) OR user_id = (SELECT current_app_user_id()))',
            t);
    END LOOP;
END
$$;

ALTER TABLE signing_keys ENABLE ROW LEVEL SECURITY;
ALTER TABLE signing_keys FORCE ROW LEVEL SECURITY;
CREATE POLICY system_only ON signing_keys USING ((SELECT is_system_scope()));

-- Runtime privileges: data only, no schema changes, and events are insert-and-read.
GRANT SELECT, INSERT, UPDATE, DELETE ON
    organizations, users, password_history, organization_memberships, email_verification_tokens,
    password_reset_tokens, applications, oauth_clients, roles, role_permissions, user_roles, invitations,
    invitation_roles, access_policies, user_sessions, mfa_methods, webauthn_credentials, recovery_codes,
    security_policies, oauth_authorizations, refresh_tokens, authorization_consents, signing_keys, permissions
    TO iam_app;
GRANT SELECT, INSERT ON audit_events, authentication_events TO iam_app;
GRANT EXECUTE ON FUNCTION current_organization_id(), current_app_user_id(), is_system_scope(), purge_expired_events()
    TO iam_app;
