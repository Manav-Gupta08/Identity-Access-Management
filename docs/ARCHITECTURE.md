# Architecture

## Overview

The platform is a modular monolith that also serves the console. Browser and API share one origin, so session cookies
never cross sites and the console needs no CORS.

```mermaid
flowchart TB
    browser([Browser]) -->|pages| console
    browser -->|/api| api
    client([Applications and services]) -->|/oauth2, /userinfo, /.well-known| oauth
    client -->|/api| api
    subgraph platform [Platform]
        console[Console<br/>static files, security headers]
        api[Management API<br/>session cookie or service token]
        oauth[Authorization server<br/>OAuth 2.0, OpenID Connect]
        engine[Authorization engine<br/>roles, then policies]
        jobs[Housekeeping<br/>clean-up, keys, waiting mail]
        api --> engine
        oauth --> engine
    end
    platform --> pg[(PostgreSQL)]
    platform --> redis[(Redis)]
    platform --> smtp[SMTP server]
```

## Modules

Each package under `com.iam` is a module. A test fails the build when modules form a cycle, when `common` depends on
one of them, or when a controller reaches past its service into persistence.

| Module | Responsibility |
| --- | --- |
| `common` | Tenant scope, errors, hashing and encryption, rate limits, paging |
| `identity` | Global accounts, passwords, single-use links |
| `organization`, `membership` | Tenants, who belongs to them, invitations, the directory |
| `authentication` | Sign-in, registration, recovery, step-up, detection of guessing |
| `mfa` | Authenticator apps, passkeys, recovery codes |
| `session` | Creating, resolving, listing and ending sessions |
| `authorization` | Permissions, roles, access policies, the decision engine |
| `application` | Applications and their OAuth clients |
| `oauth` | Authorization server, token storage, claims, signing keys |
| `policy` | Security settings of each organization |
| `audit`, `insight` | Writing events; reading them, dashboards and export |
| `notification` | Email, stored with the change that causes it and sent after the commit |
| `maintenance` | Hourly clean-up, key rotation, renewing encryption, retention |

The console mirrors this: `src/features` has a folder for each area, `src/components` holds the shared controls, and
`src/services` holds everything that talks to the API.

## How a request is authorized

```mermaid
sequenceDiagram
    participant B as Browser
    participant S as Session filter
    participant I as Interceptor
    participant E as Engine
    participant D as Service and database
    B->>S: Request with session cookie
    S->>S: Hash the token, load session, membership and authorization version
    S->>I: Person, organization, assurance level
    I->>I: Endpoint declares no rule? Refuse
    I->>E: Does this person hold users.disable here, now?
    E->>E: Roles grant it, no policy denies it
    I->>I: Step-up needed and last proof too old? Refuse
    I->>D: Transaction opens with the tenant set
    D-->>B: Rows of this organization only
```

1. The session token is hashed and looked up with one query. The organization always comes from the session, never from
   the URL or the request body.
2. The endpoint's own annotation states what it needs. The same annotation feeds the API description, so the document
   cannot disagree with what is enforced.
3. The engine starts from the permissions of the person's roles. Access policies can then deny.
4. Every transaction tells PostgreSQL which organization it acts for, and row-level security hides all other rows.

## Signing in to an application

```mermaid
sequenceDiagram
    participant P as Person
    participant A as Application
    participant I as Platform
    P->>A: Open
    A->>I: /oauth2/authorize with PKCE challenge, state, nonce
    I->>P: Sign in, second factor, consent, as far as needed
    I->>I: Assignment, assurance level, access policies
    I->>A: Single-use code
    A->>I: Code, PKCE verifier, client credentials
    I->>I: Decide again
    I->>A: ID token, access token, refresh token
    Note over A,I: Each refresh decides again and replaces the refresh token
```

## Decisions and their trade-offs

**One process serves the console too.** The console is a handful of static files. Putting them into the same package
leaves one thing to build, start, update and watch, and makes it impossible to run a console that does not match its API.
The files are compressed once, at build time, and named after their content, so browsers keep them for good. Whoever
wants a content delivery network can put one in front.

**A modular monolith rather than services.** Signing in touches accounts, memberships, policies, sessions and the audit
log, and should either happen completely or not at all. One transaction gives that for free. The cost is that modules
scale together; the stateless process can be run several times instead.

**Accounts are global, memberships are not.** A person working with two organizations has one password and one set of
passkeys, and each organization sees only its own membership. Consequently no administrator may touch what belongs to
the person: they can send a reset link but never set a password, and cannot remove the second factors of someone who is
also a member elsewhere.

**Server-side sessions for the console, not tokens.** An opaque random cookie can be ended at once and is useless to
scripts. It costs a query per request, which a load test puts at around 5 ms at the median under load
([TESTING.md](TESTING.md#performance)).

**Row-level security in addition to filters in the code.** One forgotten `WHERE` would otherwise expose another
customer. The database role used at runtime cannot bypass the policies. The cost is a scope that must be set for every
transaction, handled by one transaction manager, and slightly more expensive plans.

**Caching by version instead of by time.** Whatever changes access also raises a number on the organization, in the same
transaction. Cached permissions are stored under that number, which each request reads together with the session. Stale
entries are never found again, on any instance, without messages between them.

**Access is decided again whenever tokens are issued.** Suspending someone or changing a policy takes effect at the next
refresh. Access tokens already issued stay valid until they expire, which each client limits to at most an hour. That is
the usual price of tokens an application can check on its own; introspection is there for those that cannot accept it.

**Tokens are stored as hashes.** Spring's own store keeps them readable. A custom store finds a grant by hashing what
the client presents, so a copy of the database contains nothing that could be replayed.

**Redis holds nothing that cannot be lost.** It keeps counters, pending sign-ins and single-use markers. When it is
unavailable, rate limits let requests through, because the account lockout in PostgreSQL still protects passwords, while
second factors and code redemption fail, because allowing them would remove a guarantee.

**Policies are data in a small language.** Conditions form a JSON tree with a fixed set of attributes and operators,
checked when saved. A general scripting language would be more expressive, but it would run customers' code inside the
identity provider.

**Policies can only narrow management permissions.** They never grant any, and managing policies itself cannot be
restricted, so an organization cannot lock itself out.

**Virtual threads, blocking code.** Requests mostly wait for the database. Virtual threads make that cheap without
reactive code. Password hashing uses 19 MiB per attempt, so a semaphore bounds how many run at once.

**Email goes through an outbox in the database.** A message is stored in the same transaction as the change that causes
it, so nobody receives a link for something that was rolled back, and no message is lost when the process dies or the
mail server is down. It is sent right after the commit; what fails is tried again at growing intervals for a day. The
price is that a message can arrive twice, if the process dies between the mail server's answer and removing the row.
Messages contain links that work like keys, so they are encrypted while they wait.

## Running several instances

Instances keep no state of their own beyond caches that validate themselves. Every hourly task is a single transaction
that can safely run twice. Waiting mail is claimed row by row, so two instances never pick the same message. Migrations
take a lock, so instances can start together.
