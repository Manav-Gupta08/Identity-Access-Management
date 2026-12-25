# Connecting applications

Applications use the platform as an OpenID Connect provider. Everything except the client's own values can be read from
`/.well-known/openid-configuration`, so any established client library is a good choice. Do not write the protocol
yourself.

The console shows the samples below under **Developers**, filled in with the values of the client you choose.

## Register

1. **Applications → Register application.** Choose the type that matches where the code runs.
2. **Add a client.** Enter the exact redirect addresses. A secret is displayed once; store it in a secret manager.
3. **Assign people**, unless everyone in the organization may use the application.

| Type | For | Authenticates with | Refresh token |
| --- | --- | --- | --- |
| Web | Applications with a server | Secret and PKCE | Yes, with `offline_access` |
| Single-page | Code running in a browser | PKCE | No |
| Native | Mobile and desktop applications | PKCE | No |
| Machine | Services without a person | Secret | No |

Single-page and native clients get no refresh token because they cannot keep one safe. When the access token expires,
start the flow again. While the platform session is active, nobody has to type anything.

Redirect addresses must match exactly and use `https`. Plain `http` is accepted for `localhost`, `127.0.0.1` and
`[::1]`.

## Endpoints

| Endpoint | Purpose |
| --- | --- |
| `/.well-known/openid-configuration` | Discovery |
| `/oauth2/authorize` | Starts the sign-in |
| `/oauth2/token` | Exchanges codes, refresh tokens and client credentials |
| `/oauth2/jwks` | Public signing keys |
| `/userinfo` | Current claims of the person |
| `/oauth2/introspect` | Whether a token is still valid |
| `/oauth2/revoke` | Ends a grant |
| `/connect/logout` | Sign-out started by an application |

## Sign people in

```mermaid
sequenceDiagram
    participant B as Browser
    participant A as Your application
    participant P as Platform
    B->>A: Open a protected page
    A->>A: Create state, nonce and PKCE verifier
    A-->>B: Redirect to /oauth2/authorize
    B->>P: Sign in and consent, as far as needed
    P-->>B: Redirect back with code and state
    B->>A: Code and state
    A->>A: Compare state
    A->>P: Code, verifier, client credentials
    P-->>A: ID token, access token, refresh token
    A->>A: Validate the ID token, create an own session
```

With Node.js and `openid-client`:

```js
import * as client from 'openid-client'

const config = await client.discovery(
  new URL('https://id.example.com'),
  process.env.OIDC_CLIENT_ID,
  undefined,
  client.ClientSecretBasic(process.env.OIDC_CLIENT_SECRET),
)

// Start signing in. Keep all three values in the visitor's server-side session.
const verifier = client.randomPKCECodeVerifier()
const state = client.randomState()
const nonce = client.randomNonce()
const url = client.buildAuthorizationUrl(config, {
  redirect_uri: 'https://app.example.com/callback',
  scope: 'openid profile email roles offline_access',
  code_challenge: await client.calculatePKCECodeChallenge(verifier),
  code_challenge_method: 'S256',
  state,
  nonce,
})

// On the redirect address.
const tokens = await client.authorizationCodeGrant(config, currentUrl, {
  pkceCodeVerifier: verifier,
  expectedState: state,
  expectedNonce: nonce,
})
const { sub, name, permissions } = tokens.claims()
```

Frameworks often need only settings. Spring Boot, for example:

```yaml
spring:
  security:
    oauth2:
      client:
        provider:
          iam:
            issuer-uri: https://id.example.com
        registration:
          iam:
            client-id: your-client-id
            client-secret: ${OIDC_CLIENT_SECRET}
            scope: openid, profile, email, roles
```

`ClientSecretBasic` and `client_secret_basic` must match the method the client was registered with. The alternative is
`client_secret_post`.

### Useful parameters

| Parameter | Effect |
| --- | --- |
| `prompt=none` | Never shows a page. Returns `login_required` or `consent_required` when one would be needed |
| `prompt=login` | Asks for the credentials again |
| `max_age` | Asks again when the last sign-in is older than this many seconds |
| `acr_values=urn:iam:aal:2` | Requires a second factor |

## Scopes and claims

| Scope | Claims |
| --- | --- |
| `openid` | `sub`, and in the ID token `auth_time`, `acr`, `amr`, `sid` |
| `profile` | `name`, `preferred_username` |
| `email` | `email`, `email_verified` |
| `roles` | `roles`, `permissions` |
| `offline_access` | No claims. Issues a refresh token to web clients |

Every token contains `org_id`. Access tokens also contain `client_id`, and of the claims above only `roles` and
`permissions`, since they travel to other services that have no need for names and addresses.

- Identify people by `sub`. Addresses are not a safe key.
- `permissions` holds the permissions *your* application defined, such as `invoices.approve`. Base decisions on them
  rather than on role names, so that administrators can reorganize roles without a change to your code.
- `acr` is `urn:iam:aal:1` for one factor and `urn:iam:aal:2` for two.

## Protect your API

```js
import { createRemoteJWKSet, jwtVerify } from 'jose'

const keys = createRemoteJWKSet(new URL('https://id.example.com/oauth2/jwks'))

export async function authenticate(token) {
  const { payload } = await jwtVerify(token, keys, {
    issuer: 'https://id.example.com',
    audience: 'https://api.example.com',
    algorithms: ['RS256'],
  })
  return payload
}
```

- **Check the audience.** It is the one entered for the client, or its client ID. Without this check, a token issued for
  another application would work on yours.
- **Fetch the keys, do not copy them.** They change about once a month. New ones are published ten minutes before use.
- **Never accept an ID token as an access token.**

A signature does not show that access was withdrawn a moment ago. If that matters, ask `/oauth2/introspect` with the
credentials of any confidential client in the same organization, or keep access tokens short.

## Refresh

Each refresh returns a new refresh token and invalidates the one used. Store the new one before doing anything else, and
never refresh the same session twice in parallel: presenting a used token looks like theft and ends the grant.

Roles and permissions are read again at every refresh. `invalid_grant` means that access has ended. End your own session
as well and send the person to sign in.

## Sign out

End your own session, then send the browser to the platform:

```js
const url = client.buildEndSessionUrl(config, {
  id_token_hint: idToken,
  post_logout_redirect_uri: 'https://app.example.com/',
})
```

The address must be registered for the client. The platform does not notify other applications, which keep their own
sessions until their next refresh.

## Services

```sh
curl https://id.example.com/oauth2/token \
  --user "$OIDC_CLIENT_ID:$OIDC_CLIENT_SECRET" \
  --data grant_type=client_credentials \
  --data-urlencode "scope=users.read audit.read"
```

A machine client can be granted permissions of the management API as scopes. The token then works for `/api/v1`:

```sh
curl https://id.example.com/api/v1/users --header "Authorization: Bearer $ACCESS_TOKEN"
```

Operations that need step-up are closed to services. Request a new token when the old one is about to expire.

## When it does not work

| Symptom | Usual cause |
| --- | --- |
| The platform shows an error page instead of redirecting | Unknown client or a redirect address that is not registered. It does not redirect to addresses it does not know |
| `invalid_request` mentioning `code_challenge` | PKCE is missing or uses `plain` |
| `invalid_client` | Wrong secret, or sent by a method other than the registered one |
| `invalid_grant` on the first exchange | Code older than a minute, already used, wrong verifier, or a different `redirect_uri` |
| `invalid_grant` on refresh | Access or session ended, or the token was used twice |
| `access_denied` | The person is not assigned, or an access policy denied it. The audit log says which |
| `invalid_scope` | The client, or the organization, does not allow the scope |
| Browser reports a CORS error | Only the origins of a public client's redirect addresses may call the token endpoint |

[examples/demo-client](../examples/demo-client) shows all of this in one small program.
