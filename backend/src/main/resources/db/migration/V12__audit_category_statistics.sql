-- Nearly all events fall into a few categories, so a sample can miss the others. PostgreSQL then takes
-- every category for a common one and looks for the latest security events by walking through all
-- events. Declaring how many categories there are keeps it on audit_events_org_category_idx.
ALTER TABLE audit_events ALTER COLUMN category SET (n_distinct = 8);
ANALYZE audit_events;
