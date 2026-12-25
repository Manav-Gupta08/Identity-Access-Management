# Development

## Requirements

The programs listed in the [README](../README.md#run-it-locally). `initdb`, `redis-server` and `mailpit` must be on the
path; the scripts find PostgreSQL by themselves where Homebrew and Debian put it.

## Working on the code

```sh
./scripts/dev.sh                                # backend from its sources, on port 8081
cd frontend && npm install && npm run dev       # console, in a second terminal
```

Open <http://localhost:5173>. Vite forwards API requests to the backend, so cookies behave as in production. Emails
arrive at <http://localhost:5453>, and the links in them lead back to Vite.

The script starts PostgreSQL, Redis and a mail catcher with data of their own, so it can run beside
`./scripts/start.sh`. `./scripts/dev.sh --reset` removes the development data.

| | Console | Platform | PostgreSQL, Redis, SMTP, mail page |
| --- | --- | --- | --- |
| `start.sh` | 8080 | 8080 | 5440 to 5443 |
| `dev.sh` | 5173 | 8081 | 5450 to 5453 |
| `e2e.sh` | 8090 | 8090 | 5460 to 5463 |

## Layout

```text
backend/src/main/java/com/iam/<module>       one package for each module
backend/src/main/resources/db/migration      schema
frontend/src/features/<area>                 screens
frontend/src/components                      shared controls
frontend/src/services                        API client, types, queries
frontend/e2e                                 browser tests
infrastructure                               database roles, systemd unit
examples/demo-client                         application that signs in through the platform
scripts                                      build, start, development, demo data, browser and load tests
```

## Conventions

**Backend**

- Every endpoint carries `@RequiresPermission`, `@SelfService` or `@PublicEndpoint`. Without one it is refused, and
  `ArchitectureTest` fails.
- Use `@Transactional` for anything in an organization. `@SystemTransactional` sees all tenants, so it needs a good
  reason and an explicit condition on the organization or person.
- Never ask for a second database connection while holding one, for example by loading something inside a row mapper or
  with `REQUIRES_NEW` inside a transaction. The integration tests run on a single connection, so such code fails there.
- Take the organization from `CurrentAccess`, never from a parameter.
- Take the time from the injected `Clock`.
- Send mail through `Notifications` inside the transaction that causes it.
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
