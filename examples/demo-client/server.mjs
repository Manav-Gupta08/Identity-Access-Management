// A server-rendered application that uses the platform for sign-in, authorization and sign-out.
// It knows nothing about the platform beyond its issuer address: everything else comes from discovery.
import { randomBytes } from 'node:crypto'
import { createServer } from 'node:http'
import * as client from 'openid-client'
import { page } from './view.mjs'

const settings = {
  issuer: process.env.OIDC_ISSUER ?? 'http://localhost:8080',
  clientId: process.env.OIDC_CLIENT_ID,
  clientSecret: process.env.OIDC_CLIENT_SECRET,
  origin: process.env.APP_ORIGIN ?? 'http://localhost:4000',
}
if (!settings.clientId || !settings.clientSecret) {
  console.error('Set OIDC_CLIENT_ID and OIDC_CLIENT_SECRET to the values shown when the client was created.')
  process.exit(1)
}

const secure = settings.origin.startsWith('https:')
const redirectUri = `${settings.origin}/callback`
const scope = 'openid profile email roles offline_access'

const provider = await client.discovery(
  new URL(settings.issuer),
  settings.clientId,
  undefined,
  // Must match how the client was registered to send its secret.
  client.ClientSecretBasic(settings.clientSecret),
  // Plain http is acceptable only for a provider on this machine.
  settings.issuer.startsWith('http://localhost') ? { execute: [client.allowInsecureRequests] } : undefined,
)

// Kept in memory to stay readable. A real application would use a shared store.
const sessions = new Map()
const SESSION_LIFETIME = 8 * 60 * 60 * 1000

function newSession(data) {
  for (const [id, session] of sessions) if (session.expiresAt < Date.now()) sessions.delete(id)
  const id = randomBytes(32).toString('base64url')
  sessions.set(id, { ...data, csrf: randomBytes(16).toString('base64url'), expiresAt: Date.now() + SESSION_LIFETIME })
  return id
}

function currentSession(request) {
  const id = /(?:^|; )demo_session=([\w-]+)/.exec(request.headers.cookie ?? '')?.[1]
  const session = id && sessions.get(id)
  if (!session || session.expiresAt < Date.now()) return undefined
  return { id, session }
}

const cookie = (id, maxAge = SESSION_LIFETIME / 1000) =>
  `demo_session=${id}; Path=/; HttpOnly; SameSite=Lax; Max-Age=${maxAge}${secure ? '; Secure' : ''}`

function redirect(response, location, headers = {}) {
  response.writeHead(303, { Location: String(location), 'Cache-Control': 'no-store', ...headers }).end()
}

function render(response, view, status = 200) {
  response
    .writeHead(status, {
      'Content-Type': 'text/html; charset=utf-8',
      'Cache-Control': 'no-store',
      'Content-Security-Policy': "default-src 'none'; style-src 'self'; frame-ancestors 'none'; base-uri 'none'",
      'X-Content-Type-Options': 'nosniff',
    })
    .end(page(view))
}

async function signIn(request, response) {
  const verifier = client.randomPKCECodeVerifier()
  const state = client.randomState()
  const nonce = client.randomNonce()
  const id = newSession({ pending: { verifier, state, nonce } })
  const url = client.buildAuthorizationUrl(provider, {
    redirect_uri: redirectUri,
    scope,
    state,
    nonce,
    code_challenge: await client.calculatePKCECodeChallenge(verifier),
    code_challenge_method: 'S256',
  })
  redirect(response, url, { 'Set-Cookie': cookie(id) })
}

async function finishSignIn(request, response) {
  const current = currentSession(request)
  if (!current?.session.pending) return redirect(response, '/')
  const { verifier, state, nonce } = current.session.pending
  sessions.delete(current.id)
  const tokens = await client.authorizationCodeGrant(provider, new URL(request.url, settings.origin), {
    pkceCodeVerifier: verifier,
    expectedState: state,
    expectedNonce: nonce,
  })
  // A new identifier after signing in, so one planted beforehand is worthless.
  const id = newSession({ claims: tokens.claims(), tokens })
  redirect(response, '/', { 'Set-Cookie': cookie(id) })
}

/** Exchanges the refresh token. Roles and permissions can change with it, or access can end. */
async function refresh(session) {
  const tokens = await client.refreshTokenGrant(provider, session.tokens.refresh_token)
  session.tokens = tokens
  session.claims = tokens.claims() ?? session.claims
}

async function signOut(current, response) {
  sessions.delete(current.id)
  const url = client.buildEndSessionUrl(provider, {
    id_token_hint: current.session.tokens.id_token,
    post_logout_redirect_uri: `${settings.origin}/`,
  })
  redirect(response, url, { 'Set-Cookie': cookie('', 0) })
}

async function form(request) {
  let body = ''
  for await (const chunk of request) {
    body += chunk
    if (body.length > 10_000) throw new Error('Request too large')
  }
  return new URLSearchParams(body)
}

async function handle(request, response) {
  const { pathname } = new URL(request.url, settings.origin)
  const route = `${request.method} ${pathname}`
  if (route === 'GET /style.css') {
    const { style } = await import('./view.mjs')
    return response.writeHead(200, { 'Content-Type': 'text/css', 'Cache-Control': 'max-age=3600' }).end(style)
  }
  if (route === 'GET /login') return signIn(request, response)
  if (route === 'GET /callback') return finishSignIn(request, response)

  const current = currentSession(request)
  const session = current?.session.claims ? current.session : undefined
  if (route === 'GET /') return render(response, { session, issuer: settings.issuer })
  if (request.method !== 'POST' || !session) return render(response, { problem: 'Page not found' }, 404)

  const fields = await form(request)
  if (fields.get('csrf') !== session.csrf) return render(response, { problem: 'Reload the page and try again' }, 403)
  if (pathname === '/logout') return signOut(current, response)
  if (pathname === '/refresh') {
    await refresh(session)
    return redirect(response, '/')
  }
  if (pathname === '/invoices/approve') {
    // The button is hidden without the permission, but only this check protects the action.
    if (!session.claims.permissions?.includes('invoices.approve')) {
      return render(response, { session, problem: 'You are not allowed to approve invoices' }, 403)
    }
    session.approved = true
    return redirect(response, '/')
  }
  return render(response, { session, problem: 'Page not found' }, 404)
}

const server = createServer((request, response) => {
  handle(request, response).catch((error) => {
    const current = currentSession(request)
    // A refused refresh means access ended at the provider, so it ends here as well.
    if (error.error === 'invalid_grant' && current) sessions.delete(current.id)
    console.error(error.error ?? error.name, error.error_description ?? error.message)
    render(response, { problem: error.error_description ?? 'Signing in did not work. Please try again.' }, 400)
  })
})
server.listen(Number(new URL(settings.origin).port || 80), () => {
  console.log(`Demo application on ${settings.origin}, signing in through ${settings.issuer}`)
})
for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, () => server.close(() => process.exit(0)))
