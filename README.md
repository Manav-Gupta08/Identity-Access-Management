# Identity and Access Management

A multi-tenant platform that answers two questions for a company's software: *who is this?* and *what may they do?*
Organizations manage their people, roles and security rules in one place, and applications sign those people in through
OpenID Connect instead of keeping passwords of their own.

![Dashboard with members, sign-ins and security events](docs/images/dashboard.png)

## What it does

| Area | Capabilities |
| --- | --- |
| People | Registration, invitations, activation, suspension, deactivation, custom attributes |
| Signing in | Passwords (Argon2id), authenticator apps, passkeys, recovery codes, lockout, password recovery |
| Applications | OAuth 2.0 and OpenID Connect provider for web, single-page, native and service applications |
| Authorization | Roles with inheritance, permissions defined by applications, attribute-based access policies |
| Sessions | Server-side sessions that can be listed and ended at once, by their owner or an administrator |
| Oversight | Append-only audit log, sign-in history, security dashboard, CSV and JSON export |
| Tenancy | Every organization isolated twice: in the services and by PostgreSQL row-level security |
| Self-service | People manage their own profile, email address, factors, sessions and connected applications |

## Architecture

```mermaid
flowchart LR
    person([Person]) -- console --> platform
    app([Applications]) -- OpenID Connect --> platform
    service([Services]) -- management API --> platform
    platform[One process<br/>console and modular backend]
    platform --> db[(PostgreSQL<br/>row-level security)]
    platform --> redis[(Redis<br/>limits, one-time state)]
    platform --> mail[SMTP]
```

One process serves the console and the API. It is divided into modules, and tests keep their dependencies free of cycles.
PostgreSQL holds everything that matters; Redis holds only short-lived state.
[ARCHITECTURE.md](docs/ARCHITECTURE.md) explains the decisions and what they cost.

**Backend:** Java 21, Spring Boot 4, Spring Security with its authorization server, PostgreSQL, Redis, Flyway.
**Frontend:** React 19, TypeScript, TanStack Query, Tailwind CSS 4, Vite.
**Tests:** JUnit, ArchUnit, Vitest, Playwright, axe.

## Run it locally

You need these programs. On macOS, `brew install postgresql@16 redis mailpit openjdk@21 maven node` provides them all;
Homebrew prints how to put its JDK on the path.

| Program | Version |
| --- | --- |
| PostgreSQL | 16 or newer |
| Redis | 7 or newer |
| [Mailpit](https://mailpit.axllent.org), which catches outgoing mail | 1.35 or newer |
| JDK | 21 or newer |
| Maven | 3.9 |
| Node.js | 22.22.2 or newer |

```sh
./scripts/start.sh                    # builds and starts everything; stop with Ctrl+C
node scripts/seed-demo.mjs            # in a second terminal, optional: a demo organization; prints how to sign in
```

- Console: <http://localhost:8080>
- Mail sent by the platform: <http://localhost:5443>

The script writes a configuration with random secrets and starts its own PostgreSQL, Redis and Mailpit on ports 5440 to
5443. A database you already run is neither used nor changed. Everything together takes less than 400 MB of memory.
`./scripts/start.sh --reset` removes the data again.

Without the demo data, choose **Create an organization** on the sign-in page and open the verification link from the
mail page.

## Sign people in to your application

Register an application in the console, create a client for it, and give its values to any OpenID Connect library:

```js
import * as client from 'openid-client'

const config = await client.discovery(
  new URL('https://id.example.com'),
  process.env.OIDC_CLIENT_ID,
  undefined,
  client.ClientSecretBasic(process.env.OIDC_CLIENT_SECRET),
)
```

[examples/demo-client](examples/demo-client) is a complete application: it signs people in, shows only what their
permissions allow, refreshes access and signs out. The seed script prints the command that starts it.
[OAUTH_INTEGRATION.md](docs/OAUTH_INTEGRATION.md) covers every kind of client.

## Security model

- **Denied by default.** An endpoint that does not declare who may call it is refused, and a test fails the build.
- **Tenants are isolated twice.** Services filter by the organization of the session, and the database refuses rows of
  any other organization to the role the application runs as.
- **Nothing reusable is stored readable.** Sessions, codes, tokens and client secrets are kept as hashes; authenticator
  seeds and signing keys are encrypted.
- **Sensitive changes need a fresh proof of identity**, checked by the server rather than the interface.
- **Nobody can grant what they do not hold.**

Read [SECURITY.md](docs/SECURITY.md) for the controls and [THREAT_MODEL.md](docs/THREAT_MODEL.md) for what they defend
against, including the risks that remain.

## Screens

| | |
| --- | --- |
| ![Security center](docs/images/security.png) Security center | ![User directory](docs/images/users.png) User directory |
| ![Access policies](docs/images/policies.png) Access policies | ![Roles in the light theme](docs/images/roles.png) Roles, light theme |
| ![Integration guide](docs/images/developers.png) Integration guide | ![Sign-in page](docs/images/login.png) Sign-in |

## Current limitations

- Interoperability is tested with one independent OpenID Connect library, `openid-client`. The platform has not been
  through the OpenID Foundation's conformance suite and claims no certification.
- No SAML, SCIM, social login, or federation with other identity providers.
- Access tokens are signed and self-contained, so an application that only checks the signature accepts one until it
  expires. Those that need immediate revocation can use introspection.
- Applications are not notified when a session ends elsewhere; there is no back-channel logout. Refreshing fails at once.
- The audit log is append-only for the application, but it is not cryptographically tamper-evident. Someone with full
  control of the database could alter it.
- The encryption key is supplied by the environment. It can be replaced, but there is no integration with a key
  management service.
- The interface is in English only.
- Browser tests run in Chromium.

## Documentation

| Document | Contents |
| --- | --- |
| [Architecture](docs/ARCHITECTURE.md) | Modules, request flow, decisions and trade-offs |
| [Database design](docs/DATABASE_DESIGN.md) | Tables, constraints, tenant isolation, indexes |
| [Security](docs/SECURITY.md) | How each control works and its parameters |
| [Threat model](docs/THREAT_MODEL.md) | Attackers, threats, mitigations, remaining risks |
| [API](docs/API_DOCUMENTATION.md) | Conventions, errors, every operation |
| [OAuth integration](docs/OAUTH_INTEGRATION.md) | Connecting applications and services |
| [Development](docs/DEVELOPMENT.md) | Working on the code |
| [Deployment](docs/DEPLOYMENT.md) | Running it in production |
| [Testing](docs/TESTING.md) | What is tested, how, and measured performance |

## License

[MIT](LICENSE). The list of common passwords comes from [SecLists](https://github.com/danielmiessler/SecLists), also
under the MIT license, which is reproduced in [NOTICE](NOTICE).
