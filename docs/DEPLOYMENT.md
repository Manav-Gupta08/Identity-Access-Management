# Deployment

`./scripts/build.sh` packages everything into one file, `iam.jar`, and prints where it is. It needs Java 21 or newer,
PostgreSQL 16 or newer, Redis 7 or newer and a mail server. The scripts that start the platform on a developer's machine
are not meant for production, because their mail goes nowhere and their memory settings suit a single person.

```mermaid
flowchart LR
    internet((Internet)) -- https --> lb[Load balancer<br/>terminates TLS]
    lb -- http --> p1[Platform<br/>port 8080]
    lb -- http --> p2[Platform<br/>port 8080]
    p1 & p2 --> pg[(PostgreSQL)]
    p1 & p2 --> redis[(Redis)]
    p1 & p2 --> mail[Mail server]
    metrics[Monitoring] -. port 9090 .-> p1 & p2
```

## Installing on a Linux server

1. Create an empty database, and in it the two roles, as a PostgreSQL superuser:

   ```sh
   export IAM_DB_OWNER_PASSWORD=… IAM_DB_APP_PASSWORD=…
   createdb iam
   psql --dbname=iam --file=infrastructure/roles.sql
   ```

2. Copy `iam.jar` to `/opt/iam/iam.jar`.
3. Write the settings below to `/etc/iam/settings`, one `NAME=value` on each line, readable only by root.
4. Copy `infrastructure/iam.service` to `/etc/systemd/system` and run `systemctl enable --now iam`.

The unit runs the platform as a user without rights, with a read-only file system. The first start creates the schema.

## Checklist

1. **Choose the public address and keep it.** `IAM_PUBLIC_URL` is the issuer in every token and the domain passkeys are
   bound to. After a change, applications need a new configuration and people need new passkeys. It must begin with
   `https://`, which also limits cookies to encrypted connections.
2. **Terminate TLS** in front of the platform and pass on `X-Forwarded-For` and `X-Forwarded-Proto`.
3. **Name your load balancer** in `IAM_TRUSTED_PROXIES`, for example `10.0.0.0/16`. Otherwise all visitors appear to
   share its address and therefore one sign-in limit. List only addresses you control, because their headers are
   believed.
4. **Generate secrets**: `openssl rand -base64 32` for each of the two keys, and long random passwords.
5. **Keep a copy of `IAM_ENCRYPTION_KEY` and `IAM_HMAC_KEY`** apart from the database backups.
6. **Configure a mail server.** Nobody can verify an address or recover a password without it.
7. **Decide who may register.** With `IAM_REGISTRATION_ENABLED=false`, name the first owner in
   `IAM_BOOTSTRAP_OWNER_EMAIL`. They receive an activation link when the empty platform starts.
8. **Keep port 9090 private.** It serves health and metrics without authentication, and only to the same machine unless
   `MANAGEMENT_ADDRESS` says otherwise.

## Settings

| Variable | Default | Meaning |
| --- | --- | --- |
| `IAM_PUBLIC_URL` | | Address people open, and the issuer |
| `IAM_TRUSTED_PROXIES` | | Load balancers whose `X-Forwarded-*` headers are believed: addresses or ranges, separated by commas |
| `IAM_ENCRYPTION_KEY`, `IAM_HMAC_KEY` | | 32 random bytes each, base64 |
| `IAM_ENCRYPTION_KEY_PREVIOUS` | | The key being replaced, see [below](#replacing-the-encryption-key) |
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
| `PORT`, `MANAGEMENT_PORT` | `8080`, `9090` | Ports |
| `MANAGEMENT_ADDRESS` | `127.0.0.1` | Address on which health and metrics answer. `0.0.0.0` for all |
| `LOG_FORMAT` | `ecs` | JSON logs. Empty for plain text |

## PostgreSQL

The roles must be called `iam_owner` and `iam_app`, as `infrastructure/roles.sql` creates them. `iam_app` must not own the
tables, be a superuser or have `BYPASSRLS`, because any of these
would switch off the isolation between organizations.

Each instance opens up to `IAM_DB_POOL_SIZE` connections. The platform has not been tested behind an external connection
pooler.

## Redis

The memory policy must be `noeviction`: evicting a counter would lift a limit, and evicting a
marker would allow a code to be used again. Persistence is not needed. A restart interrupts sign-ins that are waiting
for a second factor, and people start those again.

## Operation

**Health.** `/actuator/health/liveness` and `/actuator/health/readiness` on port 9090. Readiness includes PostgreSQL and
Redis. A load balancer that cannot reach that port can ask for `/api/v1/auth/session` instead, which shows only that the
process answers.

**Metrics.** `/actuator/prometheus` on port 9090. Watch request latency, connection pool usage and the rate of 401, 403
and 429 responses.

**Logs.** JSON on standard output. The `X-Correlation-Id` of a response appears in the logs, in error messages and in
the audit log.

**Updates.** Replace the file and restart. Migrations run at the start, and only one instance runs them at a time. On
`SIGTERM` the platform finishes requests in flight for up to 20 seconds, so allow at least 30 before killing it.

**Backup.** Back up PostgreSQL. A backup is of no use without `IAM_ENCRYPTION_KEY`: authenticator apps and signing keys
would be unreadable. Practise restoring.

**Mail.** What the mail server does not accept waits in the table `outgoing_mail` and is tried again for a day. Rows
with many `attempts` mean that the mail server refuses or cannot be reached; the log says why.

**Memory.** Under the load described in [TESTING.md](TESTING.md#performance) and with a heap of at most 512 MB, the
platform used 490 MB. Password hashing takes 19 MiB for each concurrent hash, limited by the number of processors.

## Replacing the encryption key

With one instance:

1. Set `IAM_ENCRYPTION_KEY` to a new key and `IAM_ENCRYPTION_KEY_PREVIOUS` to the old one, and restart. The platform
   reads with both and writes with the new one.
2. Housekeeping starts a minute later and encrypts authenticator seeds and signing keys anew. The log says how many.
3. After a day, when no mail encrypted with the old key can be waiting any more, remove `IAM_ENCRYPTION_KEY_PREVIOUS` and
   restart.

With several instances, first give all of them the new key as `IAM_ENCRYPTION_KEY_PREVIOUS`, so that each can read what
another one writes. Then exchange the two values and go on with step 2.

Backups made before still need the old key.

## In an emergency

| Situation | Action |
| --- | --- |
| A client secret leaked | Rotate it on the client's page. The old one stops working at once |
| An account was taken over | Suspend the member, which ends sessions and grants. Then reset factors and send a reset link |
| A signing key leaked | Delete the rows of `signing_keys` as the database superuser and restart the platform. A new key is created, and tokens signed with the old ones are no longer accepted |
| The encryption key leaked | Replace it as described above. Whoever also has a copy of the database could read authenticator seeds and signing keys, so replace those as well: treat the signing keys as leaked and reset the factors |
