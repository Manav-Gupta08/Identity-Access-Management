-- Mail waits here until the mail server has accepted it, so none is lost with a crash or an outage.
-- Links in it carry single-use tokens, which is why the content is encrypted.
CREATE TABLE outgoing_mail (
    id              uuid        PRIMARY KEY,
    content         bytea       NOT NULL,
    attempts        smallint    NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX outgoing_mail_due_idx ON outgoing_mail (next_attempt_at);

-- Any transaction may add mail, whichever tenant it belongs to. Only delivery can read it.
ALTER TABLE outgoing_mail ENABLE ROW LEVEL SECURITY;
ALTER TABLE outgoing_mail FORCE ROW LEVEL SECURITY;
CREATE POLICY system_only ON outgoing_mail USING ((SELECT is_system_scope()));
CREATE POLICY anyone_may_add ON outgoing_mail FOR INSERT WITH CHECK (true);
GRANT SELECT, INSERT, UPDATE, DELETE ON outgoing_mail TO iam_app;
