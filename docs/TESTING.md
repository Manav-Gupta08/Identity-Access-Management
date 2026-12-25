# Testing

## What runs where

| Layer | Tools | Answers |
| --- | --- | --- |
| Unit | JUnit, AssertJ | Do the rules decide correctly? Policy engine, conditions, passwords, codes, encryption, redirect addresses |
| Architecture | ArchUnit | Does every endpoint declare its access rule? Are modules free of cycles? |
| Integration | Spring Boot, JUnit | Does the application behave over HTTP, with real PostgreSQL and Redis? |
| Console | Vitest, Testing Library, Mock Service Worker | Do forms, menus and errors behave? |
| Browser | Playwright, axe | Do complete journeys work in the installation as shipped? |
| Analysis | SpotBugs with FindSecBugs, oxlint, OSV | Known mistakes and vulnerable dependencies |

Nothing in the backend is tested against a substitute database. Isolation between organizations, append-only events and
single-use codes depend on what PostgreSQL and Redis really do.

## Running the tests

```sh
cd backend
mvn test                                         # unit and architecture tests
mvn verify                                       # adds the integration tests; needs PostgreSQL and Redis
mvn verify -Dit.test=OAuthFlowIT                 # a single integration test class
mvn spotless:check compile spotbugs:check        # formatting and static analysis

cd frontend
npm test
npm run lint && npm run format:check && npm run typecheck

cd ..
./scripts/e2e.sh                                 # builds, starts, tests and removes an installation
./scripts/e2e.sh sign-in.spec.ts                 # a single file
```

Integration and browser tests start their own PostgreSQL and Redis on free ports and remove them afterwards. They need
the programs to be installed, not running.

In the integration tests the platform has a single database connection. Code that needs a second one while it holds the
first would bring everything to a halt under load; here it fails every time.

Browser tests need Chromium once: `cd frontend && npx playwright install chromium`.

`mvn verify` also writes a JaCoCo coverage report. Unit and integration tests together execute about 89 percent of the
lines and 72 percent of the branches. The build sets no minimum, because the tests below matter more than the number.

## Attacks the tests carry out

| Suite | Attempts that must fail |
| --- | --- |
| `TenantIsolationIT` | Reading and changing another organization's objects through the API. Querying them directly as the database role of the application. Changing events |
| `PrivilegeEscalationIT` | Granting oneself anything, taking ownership, building a role stronger than its author, removing the last owner |
| `OAuthFlowIT` | Reusing codes and refresh tokens, leaving out PKCE, unregistered redirects, using an application's token on the management API, introspection across organizations |
| `AuthenticationIT` | Guessing passwords, finding out who has an account, reusing a reset link, joining an existing account to an organization without its password |
| `MultiFactorIT` | Guessing the second factor, reusing recovery codes and passkey answers, passkeys from another site, skipping step-up |
| `EmailChangeIT` | Moving an account without a recent proof of identity, to an address another account uses, to a domain an organization does not admit, or with a link from before a password change |
| `SessionIT` | Using a session after it ended or expired, ending someone else's, changes without a CSRF token |

## Browser journeys

Registration through the inbox to the dashboard; password recovery; moving to another email address; invitations;
authenticator app and recovery codes; passkeys with a virtual authenticator; step-up; what each role can see; suspension
that ends a session in progress; switching between organizations; trying out a policy; and single sign-on, permissions,
refresh and sign-out with the example application.

Every main screen is checked with axe in both themes, and at a width of 360 pixels for sideways scrolling. Automated
rules find only part of all accessibility problems. The console has not been tested with screen readers.

## Interoperability

The example application and the browser tests use `openid-client`, which is developed independently of this project and
validates every answer strictly. That is evidence, not a certification. The conformance suite of the OpenID Foundation
has not been run.

## Performance

`scripts/load-data.sql` adds 20,000 members and 500,000 events to an organization, and `scripts/load-test.mjs` measures
the most frequent requests. Measured with 16 parallel connections and a heap of at most 512 MB, on a laptop with 8 cores
and 8 GB of memory that ran the load generator, the databases and the platform at once:

| Request | Per second | Median | 95th percentile |
| --- | --- | --- | --- |
| Session check | 4,002 | 3.1 ms | 8.5 ms |
| Newest audit events | 2,130 | 5.9 ms | 16.1 ms |
| Dashboard | 222 | 71.6 ms | 123.6 ms |
| Directory, first page | 152 | 103.5 ms | 165.7 ms |
| Directory, search | 80 | 205.1 ms | 274.7 ms |
| Signing keys | 13,978 | 0.9 ms | 2.6 ms |

No request failed. The numbers serve to compare versions, not to size servers.

Three findings came from this test. The dashboard needed 755 ms at the median until rare events got an index of their own.
The directory became faster by choosing a page before loading its details. What remains there is counting all matches,
which grows with the size of the organization. And a dashboard that took more than a second in one run and none of the
others led to the statistics PostgreSQL keeps: when its sample missed the rare categories, it read every event to find
the latest security events. The number of categories is now declared.

To repeat it on a throwaway installation with demo data:

```sh
psql -h 127.0.0.1 -p 5440 -U postgres -d iam -v slug=northwind -f scripts/load-data.sql
LOAD_PASSWORD='…' node scripts/load-test.mjs --email 'owner address printed by the seed script'
```

## Continuous integration

`.github/workflows/ci.yml` runs everything above except the load test for each push to `main` and each pull request, and
the vulnerability scan every week as well. It uses the same scripts and services as a developer's machine.
