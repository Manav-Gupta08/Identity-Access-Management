-- Dashboards show the newest events of a few categories. Security events are rare next to routine
-- changes, so without this index finding a handful means reading most of an organization's history.
CREATE INDEX audit_events_org_category_idx
    ON audit_events (organization_id, category, occurred_at DESC, id DESC);
