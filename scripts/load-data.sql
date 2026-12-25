-- Adds 20,000 members and 500,000 audit events to one organization, for measuring how the platform
-- behaves at that size. Only for throwaway databases. Run it as the database superuser:
--   docker compose exec -T postgres psql -U postgres -d iam -v slug=northwind < scripts/load-data.sql
BEGIN;
SELECT id AS organization_id FROM organizations WHERE slug = :'slug' \gset

CREATE TEMPORARY TABLE people ON COMMIT DROP AS
SELECT gen_random_uuid() AS id, n FROM generate_series(1, 20000) AS n;

INSERT INTO users (id, email, display_name, status, email_verified_at)
SELECT id, 'person' || n || '@load.example', 'Person ' || n, 'ACTIVE', now() FROM people;

INSERT INTO organization_memberships (id, organization_id, user_id, department)
SELECT gen_random_uuid(), :'organization_id', id, 'Department ' || n % 40 FROM people;

INSERT INTO audit_events (id, organization_id, category, event_type, result, severity, actor_type,
                          actor_id, actor_label, occurred_at)
SELECT gen_random_uuid(), :'organization_id', 'IDENTITY', 'USER_UPDATED', 'SUCCESS', 'INFO', 'USER',
       id, 'person' || n || '@load.example', now() - random() * interval '90 days'
FROM people CROSS JOIN generate_series(1, 25);
COMMIT;
ANALYZE users, organization_memberships, audit_events;
