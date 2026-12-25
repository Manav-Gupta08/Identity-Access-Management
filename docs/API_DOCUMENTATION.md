# API

The management API lives under `/api/v1`. The running platform describes itself in OpenAPI format at
`/api/v1/openapi` for anyone signed in, and the console shows the same under **Developers → API reference** with
request and response fields. That description is generated from the code and takes precedence over this page.

Endpoints for applications, such as `/oauth2/token`, are covered in [OAUTH_INTEGRATION.md](OAUTH_INTEGRATION.md).

## Authentication

**Browser.** A session cookie, set by signing in. Every request that changes something also needs the value of the
`XSRF-TOKEN` cookie in the `X-XSRF-TOKEN` header.

**Services.** A bearer token from the client credentials flow, with permissions as scopes. No CSRF token is needed.
Operations marked *Step-up* and those about the signed-in person are closed to services.

The organization is always the one of the session or token. No request can name another.

```sh
curl https://id.example.com/api/v1/users?size=10 --header "Authorization: Bearer $ACCESS_TOKEN"
```

```json
{
  "items": [
    {
      "id": "0197c1f2-…",
      "email": "maya@example.com",
      "displayName": "Maya Chen",
      "status": "ACTIVE",
      "mfaEnabled": true,
      "roles": [{ "id": "0197c1f0-…", "key": "ADMIN", "name": "Administrator" }]
    }
  ],
  "page": 0,
  "size": 10,
  "total": 1
}
```

## Conventions

- Bodies are JSON. Unknown fields are refused, so typing mistakes do not pass silently.
- Times are ISO 8601 in UTC, identifiers are UUIDs, and fields without a value are left out.
- **Lists** take `page`, starting at 0, and `size`, at most 100 and 25 by default.
- **Event lists** take `limit` and `cursor`. Pass on the `nextCursor` of the previous answer. It is missing at the end.
- **Conflicting edits.** Objects people edit carry a `version`. Send it back with `PUT`. If someone else saved in the
  meantime, the answer is `stale_version` and nothing is changed.
- **Secrets** are returned once, when they are created.

| List | Filters |
| --- | --- |
| `/users` | `search`, `status`, `roleId`, `mfa`, `sort` (`name`, `created`, `lastLogin`, with `-` for descending) |
| `/applications` | `search`, `status` |
| `/sessions` | `search` |
| `/roles`, `/permissions` | `applicationId` |
| `/audit-events` | `from`, `to`, `category`, `type`, `result`, `severity`, `actorId`, `search` |
| `/audit-events/export` | The same, and `format` (`CSV` or `JSON`). At most 100,000 events |
| `/authentication-events` | `from`, `to`, `result`, `userId`, `search` |

## Errors

Errors are problem documents (`application/problem+json`, RFC 9457):

```json
{
  "title": "Bad Request",
  "status": 400,
  "detail": "The request is not valid",
  "code": "validation_failed",
  "correlationId": "369696d6-db28-41e5-82a1-b7052c986fd8",
  "errors": [{ "field": "email", "message": "must be a well-formed email address" }]
}
```

Act on `code`, which stays the same. `detail` is meant for people and may be reworded. The `correlationId` finds the
request in logs and in the audit log.

| Code | Status | Meaning |
| --- | --- | --- |
| `validation_failed` | 400 | See `errors` |
| `invalid_token` | 400 | A link is invalid, used or expired |
| `unauthenticated` | 401 | Not signed in, or the session has ended |
| `invalid_credentials` | 401 | Wrong email or password |
| `invalid_code` | 401 | Wrong or expired code |
| `login_expired` | 401 | The sign-in took too long. Start again |
| `access_denied` | 403 | The permission is missing or a policy denies it |
| `step_up_required` | 403 | Confirm the identity at `/auth/step-up` and repeat the request |
| `action_required` | 403 | Something must be done first. See `requiredActions` |
| `email_not_verified` | 403 | The address is not verified |
| `csrf_rejected` | 403 | The CSRF header is missing or wrong |
| `not_found` | 404 | Does not exist in this organization |
| `method_not_allowed` | 405 | The path does not support this method |
| `conflict` | 409 | Not possible in the current state |
| `stale_version` | 409 | Changed by someone else in the meantime |
| `password_rejected` | 422 | See `problems` |
| `policy_violation` | 422 | The organization's rules forbid it |
| `rate_limited` | 429 | Wait for `retryAfterSeconds`, also sent as `Retry-After` |
| `internal_error` | 500 | A fault in the platform |

An object of another organization answers `not_found`, never `access_denied`, so nobody can find out that it exists.

## Operations

Paths are relative to `/api/v1`. *Requires* names the permission. *Signed in* means any person with a session, for their
own data.

### Authentication

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `POST /auth/login` | Sign in with a password | Anyone |  |
| `POST /auth/login/code` | Answer with an authenticator or recovery code | Anyone |  |
| `POST /auth/login/passkey` | Sign in with a passkey alone | Anyone |  |
| `POST /auth/login/passkey-challenge` | Answer the second factor with a passkey | Anyone |  |
| `POST /auth/login/passkey-challenge/options` | Options for that passkey | Anyone |  |
| `POST /auth/login/passkey/options` | Options for signing in with a passkey | Anyone |  |
| `POST /auth/logout` | Sign out | Anyone |  |
| `GET /auth/session` | Who is signed in, with permissions | Anyone |  |
| `GET /auth/step-up` | Methods available for confirming | Signed in |  |
| `POST /auth/step-up` | Confirm with a password or code | Signed in |  |
| `POST /auth/step-up/passkey` | Confirm with a passkey | Signed in |  |
| `POST /auth/step-up/passkey/options` | Options for that passkey | Signed in |  |
| `POST /auth/switch-organization` | Move to another of the person's organizations | Signed in |  |

### Account access

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `POST /auth/email/resend` | Send the verification link again | Anyone |  |
| `POST /auth/email/verify` | Prove an email address with the link sent to it | Anyone |  |
| `POST /auth/invitations/accept` | Accept an invitation | Anyone |  |
| `POST /auth/invitations/preview` | Who invites whom, before accepting | Anyone |  |
| `POST /auth/organizations` | Create another organization | Signed in | Yes |
| `GET /auth/organizations/{slug}` | Name and sign-in options of an organization | Anyone |  |
| `POST /auth/password/forgot` | Request a reset link | Anyone |  |
| `POST /auth/password/reset` | Set a new password with the link | Anyone |  |
| `POST /auth/register` | Register an organization and its owner | Anyone |  |
| `POST /auth/register/member` | Join an organization that allows it | Anyone |  |

### My account

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /me` | Read the profile | Signed in |  |
| `PATCH /me` | Change the profile | Signed in |  |
| `GET /me/applications` | Applications the person can use or has connected | Signed in |  |
| `DELETE /me/applications/{id}/consent` | Disconnect an application | Signed in |  |
| `GET /me/consent-request` | What an application asks for | Signed in |  |
| `POST /me/email` | Send a link that moves the account to another address | Signed in | Yes |
| `POST /me/password` | Change the password | Signed in |  |

### Multi-factor authentication

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /me/mfa` | Enrolled factors | Signed in |  |
| `POST /me/mfa/passkeys` | Add a passkey | Signed in | Yes |
| `POST /me/mfa/passkeys/options` | Options for adding one | Signed in | Yes |
| `DELETE /me/mfa/passkeys/{id}` | Remove a passkey | Signed in | Yes |
| `POST /me/mfa/recovery-codes` | Create new recovery codes. Returned once | Signed in | Yes |
| `DELETE /me/mfa/totp` | Remove the authenticator app | Signed in | Yes |
| `POST /me/mfa/totp` | Start enrolling an authenticator app | Signed in | Yes |
| `POST /me/mfa/totp/confirm` | Finish enrolling with a code | Signed in | Yes |
| `DELETE /users/{id}/mfa` | Reset a member's factors | `users.update` | Yes |

### Sessions

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `DELETE /me/sessions` | End all other sessions | Signed in |  |
| `GET /me/sessions` | List own sessions | Signed in |  |
| `DELETE /me/sessions/{id}` | End one session | Signed in |  |
| `GET /sessions` | List active sessions | `sessions.read` |  |
| `DELETE /sessions/{id}` | End a session | `sessions.revoke` |  |
| `DELETE /users/{id}/sessions` | End a member's sessions | `sessions.revoke` |  |
| `GET /users/{id}/sessions` | List a member's sessions | `sessions.read` |  |

### Users

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /users` | Search the directory | `users.read` |  |
| `POST /users` | Create a member, who receives an activation link | `users.create` |  |
| `DELETE /users/{id}` | Remove a member from the organization | `users.disable` | Yes |
| `GET /users/{id}` | Read a member | `users.read` |  |
| `PUT /users/{id}` | Change a member | `users.update` |  |
| `POST /users/{id}/activate` | Reactivate a member | `users.disable` |  |
| `POST /users/{id}/deactivate` | Deactivate a member | `users.disable` |  |
| `POST /users/{id}/password-reset` | Send a reset link | `users.update` |  |
| `POST /users/{id}/require-password-change` | Require a new password at the next sign-in | `users.update` |  |
| `PUT /users/{id}/roles` | Replace a member's roles | `roles.assign` | Yes |
| `POST /users/{id}/suspend` | Suspend a member | `users.disable` |  |
| `POST /users/{id}/unlock` | Lift a lockout | `users.update` |  |

### Invitations

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /invitations` | List open invitations | `users.read` |  |
| `POST /invitations` | Invite someone | `users.invite` |  |
| `DELETE /invitations/{id}` | Withdraw an invitation | `users.invite` |  |
| `POST /invitations/{id}/resend` | Send it again | `users.invite` |  |

### Roles

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /permissions` | List permissions | `roles.read` |  |
| `GET /roles` | List roles | `roles.read` |  |
| `POST /roles` | Create a role | `roles.manage` | Yes |
| `DELETE /roles/{id}` | Delete a role | `roles.manage` | Yes |
| `GET /roles/{id}` | Read a role | `roles.read` |  |
| `PUT /roles/{id}` | Change a role | `roles.manage` | Yes |
| `GET /roles/{id}/members` | Who holds a role | `roles.read` |  |

### Access policies

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /access-policies` | List access policies | `policies.read` |  |
| `POST /access-policies` | Create a policy | `policies.manage` | Yes |
| `POST /access-policies/evaluate` | Try a decision without enforcing it | `policies.read` |  |
| `GET /access-policies/vocabulary` | Attributes and operators conditions may use | `policies.read` |  |
| `DELETE /access-policies/{id}` | Delete a policy | `policies.manage` | Yes |
| `GET /access-policies/{id}` | Read a policy | `policies.read` |  |
| `PUT /access-policies/{id}` | Change a policy | `policies.manage` | Yes |

### Applications

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /applications` | List applications | `applications.read` |  |
| `POST /applications` | Register an application | `applications.create` |  |
| `DELETE /applications/{id}` | Delete an application | `applications.manage` | Yes |
| `GET /applications/{id}` | Read an application | `applications.read` |  |
| `PUT /applications/{id}` | Change an application | `applications.manage` |  |
| `GET /applications/{id}/clients` | List its clients | `applications.read` |  |
| `POST /applications/{id}/clients` | Create a client. The secret is returned once | `applications.manage` | Yes |
| `DELETE /applications/{id}/clients/{clientId}` | Revoke a client | `applications.manage` | Yes |
| `PUT /applications/{id}/clients/{clientId}` | Change a client | `applications.manage` | Yes |
| `POST /applications/{id}/clients/{clientId}/secret` | Replace the secret. Returned once | `applications.manage` | Yes |
| `POST /applications/{id}/disable` | Stop sign-ins to it | `applications.manage` |  |
| `POST /applications/{id}/enable` | Allow sign-ins again | `applications.manage` |  |
| `POST /applications/{id}/permissions` | Define a permission of the application | `applications.manage` |  |
| `DELETE /applications/{id}/permissions/{key}` | Remove a permission | `applications.manage` |  |

### Organization

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /organization` | Read the organization | `organization.read` |  |
| `PATCH /organization` | Change the organization | `organization.update` |  |

### Security policy

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /security-policy` | Read the security settings | `policies.read` |  |
| `PUT /security-policy` | Change the security settings | `policies.manage` | Yes |

### Dashboards

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /dashboard` | Figures for the overview | `organization.read` |  |
| `GET /dashboard/security` | Figures for the security center | `audit.read` |  |

### Audit

| Operation | Purpose | Requires | Step-up |
| --- | --- | --- | --- |
| `GET /audit-events` | Read the audit log | `audit.read` |  |
| `GET /audit-events/export` | Export the audit log as CSV or JSON lines | `audit.export` | Yes |
| `GET /authentication-events` | Read the sign-in history | `audit.read` |  |
| `GET /me/sign-ins` | Own sign-in history | Signed in |  |
| `GET /users/{id}/activity` | Audit events about a member | `audit.read` |  |
