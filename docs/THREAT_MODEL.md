# Threat model

## What is worth protecting

1. The ability to sign in as someone else, to the platform or to a connected application.
2. The separation between organizations.
3. Credentials: passwords, factors, client secrets, signing keys.
4. Personal data in the directory and the event logs.
5. The history of who did what.

## Trust boundaries

```mermaid
flowchart LR
    subgraph internet [Not trusted]
        visitor[Visitors]
        client[Connected applications]
    end
    subgraph edge [Edge]
        lb[Load balancer, TLS]
    end
    subgraph private [Private network]
        platform[Platform] --> db[(PostgreSQL)]
        platform --> redis[(Redis)]
    end
    visitor --> lb
    client --> lb
    lb --> platform
    platform --> smtp[Mail provider]
```

Everything from outside is untrusted, including signed-in people, administrators of other organizations and registered
applications. The backend does not rely on the interface for any check. The database, in turn, does not rely on the
backend to separate tenants.

## Attackers considered

- **A stranger** with lists of leaked passwords and many addresses.
- **A member** who wants more access than they were given.
- **An administrator of one organization** who wants to reach another one.
- **A malicious or compromised application** registered with the platform.
- **Someone who steals** a token, a cookie, a backup of the database or read access to Redis.

## Threats and mitigations

### Pretending to be someone else

| Threat | Mitigation |
| --- | --- |
| Password guessing and credential stuffing | Limits per address and account, lockout, common passwords refused, alert when one address fails on many accounts |
| Phishing | Passkeys work only on the real address. Organizations can turn passwords off |
| Replaying a one-time code | The last accepted time step is stored, and a code works once |
| Session fixation | New token at sign-in and at step-up, `__Host-` cookie |
| Finding out who has an account | Same answers and similar timing whether or not an account exists |
| Moving an account to the attacker's address | Needs a recent proof of identity and a link sent to the new address. The previous address is told |
| Taking over an account by registering its address | An address must be verified first. An invitation to an existing account needs its password |

### Tampering

| Threat | Mitigation |
| --- | --- |
| Cross-site requests | `SameSite=Lax`, plus a CSRF token for every change |
| Script injection | React escapes output, strict content security policy, no inline scripts |
| SQL injection | Values are always bound. The few assembled fragments are constants |
| Spreadsheet formulas in exports | Cells that would start a formula are neutralised in CSV |
| Altering events | No right to change them and a rejecting trigger |

### Gaining rights

| Threat | Mitigation |
| --- | --- |
| Granting oneself a stronger role | Nobody can grant what they do not hold. Ownership moves only between owners |
| Calling an endpoint the interface hides | Checked on the server for each request, refused by default |
| Using an unlocked computer | Sensitive changes need a recent proof of identity, with the second factor where there is one |
| Reading another organization by its identifiers | The organization comes from the session, the services filter by it, and row-level security backs that up |
| A service token performing sensitive operations | Service tokens never satisfy step-up |

### Attacking the OAuth flows

| Threat | Mitigation |
| --- | --- |
| Stealing an authorization code | PKCE for all clients, one minute of validity, single use |
| Redirecting to an attacker | Exact comparison with registered addresses. An unknown one is never followed |
| Stealing a refresh token | Rotation. Reuse ends the whole grant and is recorded |
| Using a token of one application at another | Each access token names its audience. The management API accepts only its own |
| Asking for too much | Scopes are limited per client and per organization, with consent for applications run by others |
| Learning about foreign tokens by introspection | Answers only for tokens of the same organization |

### Stealing stored data

| Threat | Mitigation |
| --- | --- |
| Copy of the database | Tokens as hashes, passwords as Argon2id, seeds, signing keys and waiting mail encrypted with a key kept elsewhere |
| Read access to Redis | Keys are hashed, and entries live for minutes |
| Secrets in logs | Query strings are not logged, and secret types hide their content when printed |

### Denying service

| Threat | Mitigation |
| --- | --- |
| Exhausting memory with password hashing | A fixed number of hashes at once |
| Evading limits with invented addresses | Forwarding headers are believed only from named load balancers |
| Locking other people out on purpose | Lockouts are short, notify the person and do not stop passkeys or a password reset |
| Oversized or deeply nested input | Limits on sizes, pages, conditions and exports |

## Risks that remain

- **Access tokens outlive a revocation** until they expire. Keep them short, or use introspection.
- **Email is a way in.** Whoever controls a mailbox can reset the password. A second factor limits what that is worth.
- **Lockouts can annoy.** Someone who knows an address can keep triggering them for password sign-ins.
- **Infrastructure administrators are trusted.** Someone with the encryption key and the database can sign tokens. A
  database superuser can rewrite events. Exporting events to a separate system reduces this.
- **Availability of Redis.** Without it, limits per minute do not apply, and second factors and new tokens stop working.
- **Authenticators are not attested.** The platform does not verify the make of a passkey device.
- **No independent review.** The platform has not had a penetration test.
