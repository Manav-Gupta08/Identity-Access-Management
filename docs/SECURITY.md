# Security

What protects the platform and with which parameters. [THREAT_MODEL.md](THREAT_MODEL.md) looks at the same from the
attacker's side.

## Reporting a vulnerability

Please use the private vulnerability reporting on the repository's Security tab rather than a public issue.

## Passwords

- Argon2id with 19 MiB of memory, two passes and one lane, a 16-byte salt and a 32-byte hash. Hashes made with other
  parameters are renewed at the next sign-in. A semaphore limits how many are computed at once, so sign-ins cannot
  exhaust memory.
- At least 12 characters by default, at most 128. No rules about character classes, which lead to predictable passwords.
- Refused: about 38,000 common passwords, words the organization lists, the person's own name and email address, and the
  last five passwords.
- Changing a password ends the other sessions. Resetting it ends all of them.
- Administrators never see or set a password.

## Changing the email address

Whoever controls the address of an account can reset its password, so moving an account needs a recent proof of identity.
The change takes effect only when the link sent to the new address is followed. The previous address is told, links sent
earlier stop working, and a new password cancels a change that is still pending. The domains an organization admits
apply to its members' new addresses as well. Asking for an address that has an account looks no different, and its owner
is told.

## Second factors

| Factor | Details |
| --- | --- |
| Authenticator app | RFC 6238, six digits, 160-bit seed encrypted at rest. One step of drift is tolerated and a code works once |
| Passkey | WebAuthn, user verification required, bound to the platform's own address. Counts as two factors |
| Recovery codes | Ten codes of twelve characters, stored as HMAC with a separate key, each works once |

A sign-in waiting for its second factor allows five attempts within five minutes. Organizations can require a second
factor for administrators or for everyone. People who lack one can do nothing but set it up.

## Sessions

- A random 256-bit token in a cookie that is `HttpOnly`, `Secure`, `SameSite=Lax` and named with the `__Host-` prefix, so
  that no subdomain can set it. The database stores only its hash.
- Twelve hours at most and one hour without activity by default. Organizations can change both.
- Every sign-in creates a new token, and so does confirming one's identity, which defeats fixation.
- Ending a session applies to its next request and to the refresh tokens issued through it.
- State-changing requests need a CSRF token in a header in addition to the cookie.

## Step-up

Operations that could hand over control, such as assigning roles, replacing secrets, changing policies, removing factors
or exporting the audit log, need proof of identity within the last ten minutes by default. The server decides this.
Anyone with a second factor must use it here: the password alone is not accepted. Service tokens can never satisfy it.

## Authorization

- An endpoint without a declared rule is refused at runtime and fails a test.
- Permissions come from roles, which can inherit from one another. Access policies then apply: any matching deny wins,
  and once an application has an allow policy, only people who match one get in.
- Nobody can assign a role, or put a permission into one, that goes beyond what they hold themselves.
- Only owners can grant or remove ownership, and the last owner cannot be removed.
- Changes to roles and memberships apply to the very next request.
- Requests refused for a missing permission are recorded in the audit log.

## OAuth 2.0 and OpenID Connect

| Control | Value |
| --- | --- |
| Flows | Authorization code, refresh, client credentials. No implicit or password flow |
| PKCE | Required for every client, S256 only |
| Redirect addresses | Compared exactly. No wildcards or fragments; plain http only for loopback addresses |
| Authorization code | One minute, single use. A second use revokes what the first one issued |
| Refresh token | Only with `offline_access` and only for web applications. Replaced at each use; reuse ends the grant |
| Access token | RS256, between one minute and one hour, set for each client. The console suggests 15 minutes |
| Client secrets | 256 bits, shown once, stored as a hash. High entropy makes a slow hash unnecessary |
| Signing keys | RSA 2048, encrypted at rest, replaced every 30 days, announced 10 minutes ahead, published for 2 more days |
| Introspection | Only within the client's own organization |

The discovery documents list only what clients can really use.

## Guessing and flooding

| Limit per minute | Value |
| --- | --- |
| Sign-ins from one address | 30 (`IAM_LOGINS_PER_ADDRESS`) |
| Sign-ins to one account | 10 |
| Registration and recovery from one address | 10 (`IAM_RECOVERIES_PER_ADDRESS`) |
| Email changes requested by one person | 3 |
| Messages to one email address | 5 |
| Token requests from one address | 600 |

The address of a visitor is that of the connection. `X-Forwarded-For` counts only when it comes from a load balancer named
in `IAM_TRUSTED_PROXIES`, so nobody can evade a limit by inventing addresses.

After five failures, password sign-in to the account is locked for fifteen minutes by default. The response does not
reveal this; the person is told by email. Failures spread over many accounts from one address raise an alert in the audit
log.

Answers do not reveal whether an account exists. Registering a taken address looks like any other registration, and only
its owner receives a message. A password check runs for unknown accounts as well, so timing tells nothing either.

## Cryptography

Only established libraries are used: the JDK, Bouncy Castle for Argon2, Nimbus for tokens, and Spring Security. Two
independent 256-bit keys come from the environment:

- `IAM_ENCRYPTION_KEY` encrypts authenticator seeds, signing keys and waiting mail with AES-256-GCM. The owner's
  identifier is authenticated along with the data, so a value copied to another row cannot be decrypted. The key can be
  replaced while the platform keeps working ([DEPLOYMENT.md](DEPLOYMENT.md#replacing-the-encryption-key)).
- `IAM_HMAC_KEY` protects recovery codes.

## Browser

The console is served with a content security policy that starts from `default-src 'none'` and allows only its own
scripts, styles and requests. There is no inline script. Framing is forbidden, and referrers are not sent. One exception:
`form-action` is open on the consent page, because browsers apply it to the redirect back to the application.

No token or other credential is placed in `localStorage` or `sessionStorage`. The theme is the only thing stored there.
Links from emails carry their token after `#`, so it reaches neither servers nor logs, and it is removed from the address
bar at once.

## Logs and errors

Errors are problem documents (RFC 9457) with a stable code and a correlation ID, never a stack trace. Logs are JSON and
carry the same ID. Passwords, tokens and codes are not logged, and the access log leaves out query strings, which can
contain authorization codes.

## Supply chain

Versions are pinned, and the actions of the pipeline are pinned to commits. Each change and each week, the resolved
dependencies are checked against the OSV database. SpotBugs with the FindSecBugs rules runs on every change. The systemd
unit in `infrastructure` runs the platform without root, without capabilities and with a read-only file system.
