# Testing

## What runs where

| Layer | Tools | Answers |
| --- | --- | --- |
| Unit | JUnit, AssertJ | Do the rules decide correctly? Policy engine, conditions, passwords, codes, encryption, redirect addresses |
| Architecture | ArchUnit | Does every endpoint declare its access rule? Are modules free of cycles? |
| Integration | Spring Boot, Testcontainers | Does the application behave over HTTP, with real PostgreSQL and Redis? |
| Console | Vitest, Testing Library, Mock Service Worker | Do forms, menus and errors behave? |
| Browser | Playwright, axe | Do complete journeys work in the installation as shipped? |
| Analysis | SpotBugs with FindSecBugs, oxlint, OSV | Known mistakes and vulnerable dependencies |

Nothing in the backend is tested against a substitute database. Isolation between organizations, append-only events and
single-use codes depend on what PostgreSQL and Redis really do.

## Running the tests

```sh
cd backend
mvn test                                         # unit and architecture tests
mvn verify                                       # adds the integration tests; needs Docker
mvn verify -Dit.test=OAuthFlowIT                 # a single integration test class
mvn spotless:check compile spotbugs:check        # formatting and static analysis

cd frontend
npm test
npm run lint && npm run format:check && npm run typecheck

cd ..
./scripts/e2e.sh                                 # builds, starts, tests and removes a complete stack
./scripts/e2e.sh sign-in.spec.ts                 # a single file
```

Browser tests need Chromium once: `cd frontend && npx playwright install chromium`.

`mvn verify` writes a coverage report to `backend/target/site/jacoco`. Unit and integration tests together execute about
89 percent of the lines and 72 percent of the branches. The build sets no minimum, because the tests below matter more
than the number.

## Attacks the tests carry out

| Suite | Attempts that must fail |
| --- | --- |
| `TenantIsolationIT` | Reading and changing another organization's objects through the API. Querying them directly as the database role of the application. Changing events |
| `PrivilegeEscalationIT` | Granting oneself anything, taking ownership, building a role stronger than its author, removing the last owner |
| `OAuthFlowIT` | Reusing codes and refresh tokens, leaving out PKCE, unregistered redirects, using an application's token on the management API, introspection across organizations |
| `AuthenticationIT` | Guessing passwords, finding out who has an account, reusing a reset link, joining an existing account to an organization without its password |
| `MultiFactorIT` | Guessing the second factor, reusing recovery codes and passkey answers, passkeys from another site, skipping step-up |
| `SessionIT` | Using a session after it ended or expired, ending someone else's, changes without a CSRF token |

## Browser journeys

Registration through the inbox to the dashboard; password recovery; invitations; authenticator app and recovery codes;
passkeys with a virtual authenticator; step-up; what each role can see; suspension that ends a session in progress;
switching between organizations; trying out a policy; and single sign-on, permissions, refresh and sign-out with the
example application.

Every main screen is checked with axe in both themes, and at a width of 360 pixels for sideways scrolling. Automated
rules find only part of all accessibility problems. The console has not been tested with screen readers.

## Interoperability

The example application and the browser tests use `openid-client`, which is developed independently of this project and
validates every answer strictly. That is evidence, not a certification. The conformance suite of the OpenID Foundation
has not been run.

## Performance

`scripts/load-data.sql` adds 20,000 members and 500,000 events to an organization, and `scripts/load-test.mjs` measures
the most frequent requests. Measured with 16 parallel connections on a laptop with 8 cores and 8 GB of memory that ran
the load generator, the databases and the platform at once:

| Request | Per second | Median | 95th percentile |
| --- | --- | --- | --- |
| Session check | 2,419 | 5.6 ms | 13.3 ms |
| Newest audit events | 1,832 | 8.0 ms | 16.3 ms |
| Dashboard | 338 | 45.4 ms | 75.8 ms |
| Directory, first page | 193 | 75.6 ms | 157.5 ms |
| Directory, search | 148 | 101.9 ms | 176.5 ms |
| Signing keys | 16,348 | 0.9 ms | 1.8 ms |

No request failed. The numbers serve to compare versions, not to size servers.

Two findings came from this test. The dashboard needed 755 ms at the median until rare events got an index of their own.
The directory became faster by choosing a page before loading its details. What remains there is counting all matches,
which grows with the size of the organization.

To repeat it on a throwaway installation with demo data:

```sh
docker compose exec -T postgres psql -U postgres -d iam -v slug=northwind < scripts/load-data.sql
LOAD_PASSWORD='…' node scripts/load-test.mjs --email 'owner address printed by the seed script'
```

## Continuous integration

`.github/workflows/ci.yml` runs everything above except the load test for each push to `main` and each pull request, and
the vulnerability scan every week as well.
