import type { ApplicationType } from '@/services/types'

export interface SnippetContext {
  /** Whether the client is registered to send its secret in the request body instead of a header. */
  secretInBody: boolean
  issuer: string
  clientId: string
  redirectUri: string
  scopes: string
  audience: string
}

export interface Snippet {
  title: string
  text: string
  label: string
  code: string
}

/** The library refuses plain http unless told otherwise, which only suits a provider on this machine. */
const localOnly = (issuer: string) =>
  issuer.startsWith('http://')
    ? '\n  { execute: [client.allowInsecureRequests] }, // local http only'
    : ''

const nodeWeb = ({
  issuer,
  secretInBody,
  redirectUri,
  scopes,
}: SnippetContext) => `import * as client from 'openid-client'

const config = await client.discovery(
  new URL('${issuer}'),
  process.env.OIDC_CLIENT_ID,
  undefined,
  client.${secretInBody ? 'ClientSecretPost' : 'ClientSecretBasic'}(process.env.OIDC_CLIENT_SECRET),${localOnly(issuer)}
)

// Start signing in. Keep verifier and state in the visitor's server-side session.
const verifier = client.randomPKCECodeVerifier()
const state = client.randomState()
const url = client.buildAuthorizationUrl(config, {
  redirect_uri: '${redirectUri}',
  scope: '${scopes}',
  code_challenge: await client.calculatePKCECodeChallenge(verifier),
  code_challenge_method: 'S256',
  state,
})

// On the redirect address: exchange the code and read who signed in.
const tokens = await client.authorizationCodeGrant(config, currentUrl, {
  pkceCodeVerifier: verifier,
  expectedState: state,
})
const { sub, name, email } = tokens.claims()`

const spring = ({ issuer, clientId, scopes, secretInBody }: SnippetContext) => `spring:
  security:
    oauth2:
      client:
        provider:
          iam:
            issuer-uri: ${issuer}
        registration:
          iam:
            client-id: ${clientId}
            client-secret: \${OIDC_CLIENT_SECRET}
            client-authentication-method: ${secretInBody ? 'client_secret_post' : 'client_secret_basic'}
            scope: ${scopes.split(' ').join(', ')}`

const browser = ({
  issuer,
  clientId,
  redirectUri,
  scopes,
}: SnippetContext) => `import * as client from 'openid-client'

// No secret: anything shipped to a browser can be read by its user. PKCE protects the exchange.
const config = await client.discovery(
  new URL('${issuer}'),
  '${clientId}',
  undefined,
  client.None(),${localOnly(issuer)}
)

const verifier = client.randomPKCECodeVerifier()
const state = client.randomState()
sessionStorage.setItem('oidc', JSON.stringify({ verifier, state }))
location.assign(client.buildAuthorizationUrl(config, {
  redirect_uri: '${redirectUri}',
  scope: '${scopes}',
  code_challenge: await client.calculatePKCECodeChallenge(verifier),
  code_challenge_method: 'S256',
  state,
}))`

const machine = ({
  issuer,
  scopes,
  secretInBody,
}: SnippetContext) => `curl ${issuer}/oauth2/token \\
  ${
    secretInBody
      ? '--data "client_id=$OIDC_CLIENT_ID&client_secret=$OIDC_CLIENT_SECRET"'
      : '--user "$OIDC_CLIENT_ID:$OIDC_CLIENT_SECRET"'
  } \\
  --data grant_type=client_credentials \\
  --data-urlencode "scope=${scopes}"`

const callApi = ({ issuer }: SnippetContext) => `curl ${issuer}/api/v1/users \\
  --header "Authorization: Bearer $ACCESS_TOKEN"`

const verify = ({
  issuer,
  audience,
}: SnippetContext) => `import { createRemoteJWKSet, jwtVerify } from 'jose'

const keys = createRemoteJWKSet(new URL('${issuer}/oauth2/jwks'))

export async function authenticate(token) {
  // Checks the signature, expiry, issuer and that the token was meant for this API.
  const { payload } = await jwtVerify(token, keys, {
    issuer: '${issuer}',
    audience: '${audience}',
    algorithms: ['RS256'],
  })
  return payload // sub, client_id, scope, org_id and, with the roles scope, roles and permissions
}`

/** The steps for one kind of application, filled in with the chosen client's own values. */
export function guide(type: ApplicationType, context: SnippetContext): Snippet[] {
  const verification: Snippet = {
    title: 'Protect your API',
    text: 'Any API that receives an access token must check it before trusting it. The keys rotate, so load them from the key set instead of copying them.',
    label: 'Node.js with jose',
    code: verify(context),
  }
  if (type === 'MACHINE') {
    return [
      {
        title: 'Request a token',
        text: 'The service exchanges its own credentials for a short-lived access token and repeats this when it expires. There is no refresh token.',
        label: 'Shell',
        code: machine(context),
      },
      {
        title: 'Call the management API',
        text: 'With management permissions such as users.read among its scopes, the token also works for the API described under API reference.',
        label: 'Shell',
        code: callApi(context),
      },
      verification,
    ]
  }
  if (type === 'WEB') {
    return [
      {
        title: 'Sign people in',
        text: 'Send the browser to the authorization endpoint and exchange the code it returns with. Any OpenID Connect library can do this from the issuer address alone.',
        label: 'Node.js with openid-client',
        code: nodeWeb(context),
      },
      {
        title: 'Or configure a framework',
        text: 'Frameworks with OpenID Connect support need only settings.',
        label: 'Spring Boot',
        code: spring(context),
      },
      verification,
    ]
  }
  return [
    {
      title: 'Sign people in',
      text: 'The same authorization code flow, without a client secret. When the access token expires, start the flow again: with a session still active, nobody has to type anything.',
      label: 'JavaScript with openid-client',
      code: browser(context),
    },
    verification,
  ]
}
