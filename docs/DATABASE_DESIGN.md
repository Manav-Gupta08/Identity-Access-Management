# Database design

PostgreSQL 16 or newer, with a schema managed by the Flyway migrations in `backend/src/main/resources/db/migration`.
Hibernate never changes it.

## Entities

```mermaid
erDiagram
    organizations ||--o{ organization_memberships : has
    users ||--o{ organization_memberships : "belongs through"
    organizations ||--|| security_policies : "is governed by"
    organizations ||--o{ invitations : sends
    organizations ||--o{ applications : registers
    applications ||--o{ oauth_clients : "is reached through"
    applications ||--o{ permissions : defines
    organizations ||--o{ access_policies : enforces
    roles ||--o{ role_permissions : grants
    permissions ||--o{ role_permissions : "is granted by"
    roles |o--o{ roles : inherits
    organization_memberships ||--o{ user_roles : holds
    roles ||--o{ user_roles : "is held as"
    users ||--o{ user_sessions : opens
    users ||--o{ mfa_methods : enrolls
    users ||--o{ webauthn_credentials : enrolls
    users ||--o{ recovery_codes : keeps
    oauth_clients ||--o{ oauth_authorizations : receives
    user_sessions |o--o{ oauth_authorizations : "is source of"
    oauth_authorizations ||--o{ refresh_tokens : rotates
    organizations ||--o{ audit_events : records
    organizations ||--o{ authentication_events : records
```

| Table | Notes |
| --- | --- |
| `users` | Global account. The address is stored in lowercase and is unique |
| `organization_memberships` | Links a person to an organization, with status, job title, department and attributes |
| `organizations` | `authz_version` rises with every change that affects access and serves as the cache key |
| `security_policies` | One row per organization. Each limit has a check constraint |
| `roles`, `permissions` | Built-in rows have no organization, are shared and cannot be changed at runtime |
| `user_roles` | Belongs to the membership, so leaving an organization removes its roles |
| `access_policies` | Conditions as `jsonb`, validated before they are stored |
| `user_sessions` | SHA-256 of the token, assurance level, methods used, pending actions, both expiry rules |
| `oauth_authorizations` | One grant: hashes of code and tokens, scopes, and the session it came from |
| `refresh_tokens` | One row per token, kept after rotation so that reuse is recognised |
| `signing_keys` | Public part as JWK, private part encrypted |
| `audit_events`, `authentication_events` | Append-only |
| `outgoing_mail` | Messages the mail server has not accepted yet, encrypted. Any transaction may add one, only delivery reads them |

## Principles

**The database defends its own rules.** Checks cover statuses, ranges and formats. Combined foreign keys such as
`(application_id, organization_id)` make it impossible to attach a client of one organization to an application of
another, even through a bug.

**Identifiers are UUIDv7.** They reveal nothing about how many customers exist, can be created before the insert, and
because they grow over time they keep indexes compact, unlike random ones.

**Secrets are never readable.** Random tokens are stored as SHA-256, passwords as Argon2id, recovery codes as keyed HMAC,
and what must be recovered is encrypted with AES-256-GCM, bound to the row it belongs to.

**Concurrent edits are noticed.** Rows people edit carry a version, and saving over a newer one answers with a conflict.

**Arrays and `jsonb` where the parts have no life of their own**, such as redirect addresses or scopes. They are always
read and written as a whole, and joins would add nothing.

## Tenant isolation

Two roles use the database:

| Role | Used for | Rights |
| --- | --- | --- |
| `iam_owner` | Migrations at startup | Owns the schema |
| `iam_app` | Everything else | Reads and writes data, only inserts and reads events, changes no schema, cannot bypass policies |

Each transaction begins by setting three values that end with it: `app.organization_id`, `app.user_id` and `app.system`.
Every table with tenant data has row-level security enabled and forced:

```sql
CREATE POLICY tenant_isolation ON applications
    USING ((SELECT is_system_scope()) OR organization_id = (SELECT current_organization_id()));
```

With nothing set, no tenant row is visible. The sub-selects let PostgreSQL evaluate the setting once per statement
rather than once per row. Accounts are visible only through a membership, and credentials only to their owner.

System scope is for work that has no tenant yet, such as finding the account during sign-in, or that spans all of them,
such as clean-up. It must be requested explicitly in code, and a test keeps reporting code from using it.

Resolving a session comes before any tenant is known. A `SECURITY DEFINER` function does exactly that one lookup, so the
hot path needs neither system scope nor an extra round trip.

## Events cannot be edited

`iam_app` has no right to update or delete events, and a trigger rejects both even for the owner. Retention runs through
one function that honours the period each organization chose. This stops mistakes and a compromised application. It
does not stop a database superuser, and the log is not cryptographically chained.

## Indexes

Lists are paged in the order of an index. The audit log uses a cursor of time and identifier over
`(organization_id, occurred_at DESC, id DESC)`, so the thousandth page costs as much as the first and nothing is skipped
while new events arrive.

`audit_events_org_category_idx` exists because of a measurement: security events are rare, and finding the latest few
among half a million others meant reading nearly all of them. The number of categories is declared as well
(`n_distinct`), because a sample that misses the rare ones would talk PostgreSQL out of using the index.

The member directory first selects one page by the columns that decide it and only then loads the details and roles of
those rows.

Partial indexes cover active sessions and grants, which are few compared with the finished ones.

## Changing the schema

Add a new file with the next number and never edit one that has been released. Migrations run when the platform starts.
Keep them compatible with the version still running: add first, remove in a later release.
