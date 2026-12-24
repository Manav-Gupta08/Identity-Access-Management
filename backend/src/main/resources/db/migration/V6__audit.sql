CREATE TABLE audit_events (
    id              uuid         PRIMARY KEY,
    organization_id uuid REFERENCES organizations (id) ON DELETE CASCADE,
    category        varchar(24)  NOT NULL,
    event_type      varchar(64)  NOT NULL,
    result          varchar(16)  NOT NULL,
    severity        varchar(16)  NOT NULL,
    actor_type      varchar(16)  NOT NULL,
    actor_id        uuid,
    actor_label     varchar(254),
    target_type     varchar(40),
    target_id       varchar(64),
    target_label    varchar(254),
    ip_address      inet,
    user_agent      varchar(512),
    correlation_id  varchar(64),
    metadata        jsonb        NOT NULL DEFAULT '{}',
    occurred_at     timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT audit_events_result_check CHECK (result IN ('SUCCESS', 'FAILURE', 'DENIED')),
    CONSTRAINT audit_events_severity_check CHECK (severity IN ('INFO', 'WARNING', 'CRITICAL')),
    CONSTRAINT audit_events_actor_check CHECK (actor_type IN ('USER', 'CLIENT', 'SYSTEM', 'ANONYMOUS'))
);
CREATE INDEX audit_events_org_time_idx ON audit_events (organization_id, occurred_at DESC, id DESC);
CREATE INDEX audit_events_org_type_idx ON audit_events (organization_id, event_type, occurred_at DESC);
CREATE INDEX audit_events_org_target_idx ON audit_events (organization_id, target_id, occurred_at DESC);
CREATE INDEX audit_events_org_actor_idx ON audit_events (organization_id, actor_id, occurred_at DESC);

CREATE TABLE authentication_events (
    id              uuid        PRIMARY KEY,
    organization_id uuid REFERENCES organizations (id) ON DELETE CASCADE,
    user_id         uuid REFERENCES users (id) ON DELETE SET NULL,
    session_id      uuid,
    event_type      varchar(40) NOT NULL,
    result          varchar(16) NOT NULL,
    reason          varchar(64),
    method          varchar(24),
    ip_address      inet,
    user_agent      varchar(512),
    correlation_id  varchar(64),
    occurred_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT authentication_events_result_check CHECK (result IN ('SUCCESS', 'FAILURE'))
);
CREATE INDEX authentication_events_org_time_idx ON authentication_events (organization_id, occurred_at DESC, id DESC);
CREATE INDEX authentication_events_user_time_idx ON authentication_events (user_id, occurred_at DESC);

-- The application role can insert and read events only. The trigger is a second barrier that
-- also stops the owner role from editing history by accident.
CREATE FUNCTION reject_event_mutation() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF TG_OP = 'DELETE' AND current_setting('app.retention_purge', true) = 'on' THEN
        RETURN OLD;
    END IF;
    -- Deleting a user nulls the reference; everything else about the row must stay the same.
    IF TG_OP = 'UPDATE' AND TG_TABLE_NAME = 'authentication_events'
        AND to_jsonb(NEW) - 'user_id' = to_jsonb(OLD) - 'user_id' AND to_jsonb(NEW) ->> 'user_id' IS NULL THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'events in % are append-only', TG_TABLE_NAME USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER audit_events_append_only
    BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW EXECUTE FUNCTION reject_event_mutation();
CREATE TRIGGER authentication_events_append_only
    BEFORE UPDATE OR DELETE ON authentication_events
    FOR EACH ROW EXECUTE FUNCTION reject_event_mutation();

-- The only path that removes events. It takes no arguments, so a caller cannot widen it
-- beyond each organization's configured retention.
CREATE FUNCTION purge_expired_events() RETURNS bigint
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS
$$
DECLARE
    removed bigint := 0;
    batch   bigint;
BEGIN
    PERFORM set_config('app.retention_purge', 'on', true);
    PERFORM set_config('app.system', 'on', true);

    DELETE FROM audit_events e
    USING security_policies p
    WHERE p.organization_id = e.organization_id
      AND e.occurred_at < now() - make_interval(days => p.audit_retention_days);
    GET DIAGNOSTICS removed = ROW_COUNT;

    DELETE FROM authentication_events e
    USING security_policies p
    WHERE p.organization_id = e.organization_id
      AND e.occurred_at < now() - make_interval(days => p.audit_retention_days);
    GET DIAGNOSTICS batch = ROW_COUNT;
    removed := removed + batch;

    -- Events that belong to no organization follow the default retention.
    DELETE FROM audit_events WHERE organization_id IS NULL AND occurred_at < now() - interval '365 days';
    DELETE FROM authentication_events WHERE organization_id IS NULL AND occurred_at < now() - interval '365 days';

    PERFORM set_config('app.retention_purge', 'off', true);
    RETURN removed;
END;
$$;
REVOKE ALL ON FUNCTION purge_expired_events() FROM PUBLIC;
