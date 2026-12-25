# Deployment

The compose file runs a complete installation on one machine. For more than that, run the two images, `iam/backend` and
`iam/frontend`, on the orchestrator of your choice with managed PostgreSQL and Redis.

```mermaid
flowchart LR
    internet((Internet)) -- https --> lb[Load balancer<br/>terminates TLS]
    lb -- http --> web[frontend<br/>port 8080]
    web --> b1[backend<br/>port 8080]
    web --> b2[backend<br/>port 8080]
    b1 & b2 --> pg[(PostgreSQL)]
    b1 & b2 --> redis[(Redis)]
    metrics[Monitoring] -. port 9090 .-> b1 & b2
```

## Checklist

1. **Choose the public address and keep it.** `IAM_PUBLIC_URL` is the issuer in every token and the domain passkeys are
   bound to. After a change, applications need a new configuration and people need new passkeys.
2. **Terminate TLS** in front of the frontend and pass on `Host` and `X-Forwarded-Proto`.
3. **Set `IAM_COOKIES_SECURE=true`.**
4. **Name your load balancer** in `infrastructure/nginx/trusted-proxies.conf`, for example
   `set_real_ip_from 10.0.0.0/16;`. Otherwise all visitors appear to share its address and therefore one sign-in limit.
   List only addresses you control, because their `X-Forwarded-For` header is believed.
5. **Generate secrets** with `scripts/setup.sh`, or supply your own from a secret manager.
6. **Keep a copy of `IAM_ENCRYPTION_KEY` and `IAM_HMAC_KEY`** apart from the database backups.
7. **Configure a mail server.** Nobody can verify an address or recover a password without it.
8. **Decide who may register.** With `IAM_REGISTRATION_ENABLED=false`, name the first owner in
   `IAM_BOOTSTRAP_OWNER_EMAIL`. They receive an activation link when the empty platform starts.
9. **Keep port 9090 private.** It serves health and metrics without authentication.

## Settings

| Variable | Default | Meaning |
| --- | --- | --- |
| `IAM_PUBLIC_URL` | | Address people open, and the issuer |
| `IAM_COOKIES_SECURE` | `true` | Cookies only over https |
| `IAM_ENCRYPTION_KEY`, `IAM_HMAC_KEY` | | 32 random bytes each, base64 |
| `IAM_DB_URL` | `jdbc:postgresql://localhost:5432/iam` | Database |
| `IAM_DB_OWNER_PASSWORD`, `IAM_DB_APP_PASSWORD` | | Passwords of the two database roles |
| `IAM_DB_POOL_SIZE` | `20` | Connections for each instance |
| `IAM_REDIS_URL` | `redis://localhost:6379` | Redis, with its password. `rediss://` uses TLS |
| `IAM_REGISTRATION_ENABLED` | `true` | Whether anyone may create an organization |
| `IAM_LOGINS_PER_ADDRESS` | `30` | Sign-ins per minute from one address |
| `IAM_RECOVERIES_PER_ADDRESS` | `10` | Registrations and recoveries per minute from one address |
| `IAM_BOOTSTRAP_OWNER_EMAIL` | | Creates a first organization while there is none |
| `IAM_BOOTSTRAP_OWNER_NAME` | `Administrator` | Name of its owner |
| `IAM_BOOTSTRAP_ORGANIZATION_NAME`, `IAM_BOOTSTRAP_ORGANIZATION_SLUG` | `Default organization`, `default` | Its name and short name |
| `IAM_SMTP_HOST`, `IAM_SMTP_PORT` | `localhost`, `1025` | Mail server |
| `IAM_SMTP_USERNAME`, `IAM_SMTP_PASSWORD`, `IAM_SMTP_AUTH` | , , `false` | Its credentials, and whether to use them |
| `IAM_SMTP_STARTTLS` | `false` | Encrypt the connection to it |
| `IAM_MAIL_FROM` | `no-reply@iam.local` | Sender |
| `PORT`, `MANAGEMENT_PORT` | `8080`, `9090` | Ports of the backend |
| `LOG_FORMAT` | `ecs` | JSON logs. Empty for plain text |

The compose file sets the database and Redis addresses itself and reads a few more values, described in `.env.example`.

## PostgreSQL

Create a database and the two roles as `infrastructure/postgres/init-roles.sh` does. The roles must be called
`iam_owner` and `iam_app`. `iam_app` must not own the tables, be a superuser or have `BYPASSRLS`, because any of these
would switch off the isolation between organizations.

Each backend opens up to `IAM_DB_POOL_SIZE` connections. The platform has not been tested behind an external connection
pooler.

## Redis

Memory policy must be `noeviction`, as in the compose file: evicting a counter would lift a limit, and evicting a
marker would allow a code to be used again. Persistence is not needed. A restart interrupts sign-ins that are waiting
for a second factor, and people start those again.

## Operation

**Health.** `/actuator/health/liveness` and `/actuator/health/readiness` on port 9090. Readiness includes PostgreSQL and
Redis. The frontend answers on `/healthz`.

**Metrics.** `/actuator/prometheus` on port 9090. Watch request latency, connection pool usage and the rate of 401, 403
and 429 responses.

**Logs.** JSON on standard output. The `X-Correlation-Id` of a response appears in the logs, in error messages and in
the audit log.

**Updates.** Migrations run when a backend starts, and only one instance runs them at a time. On `SIGTERM` a backend
finishes requests in flight for up to 20 seconds, so allow at least 30 before killing it.

**Backup.** Back up PostgreSQL. A backup is of no use without `IAM_ENCRYPTION_KEY`: authenticator apps and signing keys
would be unreadable. Practise restoring.

**Memory.** Under the load described in [TESTING.md](TESTING.md#performance), a backend used about 535 MB. Password
hashing takes 19 MiB for each concurrent hash, limited by the number of processors.

## In an emergency

| Situation | Action |
| --- | --- |
| A client secret leaked | Rotate it on the client's page. The old one stops working at once |
| An account was taken over | Suspend the member, which ends sessions and grants. Then reset factors and send a reset link |
| A signing key leaked | Delete the rows of `signing_keys` as the database superuser and restart the backends. A new key is created, and tokens signed with the old ones are no longer accepted |
| The encryption key leaked | There is no tool for replacing it. Whoever also has the database can read authenticator seeds and signing keys, so treat both as compromised |
