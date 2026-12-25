# Development

## Requirements

| Tool | Version | For |
| --- | --- | --- |
| Docker with Compose | Current | Databases, integration tests, the complete stack |
| JDK | 21 or newer | Backend |
| Maven | 3.9 | Backend |
| Node.js | 22.12 or newer | Console, scripts, example application |

## Working on the console

Start the complete stack once, then run Vite in front of it:

```sh
./scripts/setup.sh
docker compose up --build --wait
cd frontend && npm install && npm run dev
```

Open <http://localhost:5173>. Vite forwards API requests, so cookies behave as in production. Links in emails and
passkeys still belong to <http://localhost:8080>; use the setup below when you need them.

## Working on the backend

```sh
./scripts/dev.sh
```

This starts PostgreSQL, Redis and a mail catcher of its own, and runs the backend from its sources on port 8081. It can
run beside a complete stack. The script prints the command that starts the console against it. `./scripts/dev.sh --reset`
removes the development data.

## Layout

```text
backend/src/main/java/com/iam/<module>       one package for each module
backend/src/main/resources/db/migration      schema
frontend/src/features/<area>                 screens
frontend/src/components                      shared controls
frontend/src/services                        API client, types, queries
frontend/e2e                                 browser tests
infrastructure                               nginx, database roles
examples/demo-client                         application that signs in through the platform
scripts                                      setup, development, demo data, browser and load tests
```

## Conventions

**Backend**

- Every endpoint carries `@RequiresPermission`, `@SelfService` or `@PublicEndpoint`. Without one it is refused, and
  `ArchitectureTest` fails.
- Use `@Transactional` for anything in an organization. `@SystemTransactional` sees all tenants, so it needs a good
  reason and an explicit condition on the organization or person.
- Take the organization from `CurrentAccess`, never from a parameter.
- Take the time from the injected `Clock`.
- Throw `ApiException` with a code from `ErrorCode`. Record what an administrator would want to know with `AuditService`.
- Put a new table with tenant data under row-level security in the migration that creates it, and add it to
  `TenantIsolationIT`.
- `mvn spotless:apply` formats the code.

**Console**

- Server data lives in TanStack Query, not in a store.
- Hide what a person may not do with `useCan`, and rely on the server to refuse it.
- Colors come from the design tokens in `src/styles`, so both themes keep working.
- `npm run format` formats the code.

**Commits** each contain one complete change with a message that says what it achieves.

## Adding a permission

1. Insert it in a new migration, together with the built-in roles that receive it.
2. Add the constant to `Permissions`.
3. Use it in `@RequiresPermission`, with `stepUp = true` if misuse would hand over control.
4. Use the same key in the console with `useCan`.

## Before you push

```sh
(cd backend && mvn spotless:check verify spotbugs:check)
(cd frontend && npm run format:check && npm run lint && npm test && npm run build)
./scripts/e2e.sh
```
