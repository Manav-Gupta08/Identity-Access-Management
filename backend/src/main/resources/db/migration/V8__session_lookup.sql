-- Resolves a session token to everything needed to authorize a request, in one round trip.
--
-- This runs before the tenant is known, so it executes with the owner's rights and system scope.
-- It accepts only an exact token hash, which makes it the narrowest possible way around tenant
-- isolation. Suspending a user, membership or organization takes effect on the next request.
CREATE FUNCTION resolve_session(p_token_hash bytea)
    RETURNS TABLE (
        session_id         uuid,
        user_id            uuid,
        organization_id    uuid,
        membership_id      uuid,
        assurance_level    smallint,
        auth_methods       text[],
        required_actions   text[],
        authenticated_at   timestamptz,
        reauthenticated_at timestamptz,
        last_active_at     timestamptz,
        ip_address         text,
        email              text,
        display_name       text,
        job_title          text,
        department         text,
        attributes         text,
        organization_slug  text,
        authz_version      bigint,
        step_up_minutes    integer
    )
    LANGUAGE plpgsql STABLE SECURITY DEFINER ROWS 1
    SET search_path = public, pg_temp
AS
$$
#variable_conflict use_column
DECLARE
    previous_scope text := coalesce(current_setting('app.system', true), '');
BEGIN
    PERFORM set_config('app.system', 'on', true);
    RETURN QUERY
    SELECT s.id, s.user_id, s.organization_id, s.membership_id, s.assurance_level, s.auth_methods, s.required_actions,
           s.authenticated_at, s.reauthenticated_at, s.last_active_at, host(s.ip_address), u.email::text,
           u.display_name::text, m.job_title::text, m.department::text, m.attributes::text, o.slug::text, o.authz_version, p.step_up_window_minutes
    FROM user_sessions s
    JOIN users u ON u.id = s.user_id AND u.status = 'ACTIVE'
    JOIN organization_memberships m ON m.id = s.membership_id AND m.status = 'ACTIVE'
    JOIN organizations o ON o.id = s.organization_id AND o.status = 'ACTIVE'
    JOIN security_policies p ON p.organization_id = s.organization_id
    WHERE s.token_hash = p_token_hash
      AND s.revoked_at IS NULL
      AND s.expires_at > now()
      AND s.last_active_at > now() - make_interval(secs => s.idle_timeout_seconds);
    -- RETURN QUERY has already run the query, so the wider scope ends with this function.
    PERFORM set_config('app.system', previous_scope, true);
END;
$$;
REVOKE ALL ON FUNCTION resolve_session(bytea) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION resolve_session(bytea) TO iam_app;
