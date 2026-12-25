import { queryOptions } from '@tanstack/react-query'
import { http } from './http'
import type { AuthMethod, LoginInfo, LoginResult, SessionState } from './types'
import { getPasskey } from './webauthn'

export const sessionQuery = queryOptions({
  queryKey: ['session'],
  queryFn: ({ signal }) => http.get<SessionState>('/api/v1/auth/session', undefined, signal),
  staleTime: 60_000,
})

export const loginInfoQuery = (slug: string) =>
  queryOptions({
    queryKey: ['login-info', slug],
    queryFn: () => http.get<LoginInfo>(`/api/v1/auth/organizations/${encodeURIComponent(slug)}`),
    retry: false,
    staleTime: Infinity,
  })

type Json = Record<string, unknown>

export const auth = {
  login: (email: string, password: string, organization?: string) =>
    http.post<LoginResult>('/api/v1/auth/login', { email, password, organization }),
  loginWithCode: (method: AuthMethod, value: string) =>
    http.post<LoginResult>('/api/v1/auth/login/code', { method, value }),
  /** Completes a password sign-in with a passkey as the second step. */
  answerWithPasskey: async () => {
    const options = await http.post<Json>('/api/v1/auth/login/passkey-challenge/options')
    const credential = await getPasskey(options)
    return http.post<LoginResult>('/api/v1/auth/login/passkey-challenge', { credential })
  },
  loginWithPasskey: async (organization?: string) => {
    const options = await http.post<Json>('/api/v1/auth/login/passkey/options')
    const credential = await getPasskey(options)
    return http.post<LoginResult>('/api/v1/auth/login/passkey', { credential, organization })
  },
  stepUp: (method: AuthMethod, value: string) =>
    http.post('/api/v1/auth/step-up', { method, value }),
  stepUpWithPasskey: async () => {
    const options = await http.post<Json>('/api/v1/auth/step-up/passkey/options')
    await http.post('/api/v1/auth/step-up/passkey', { credential: await getPasskey(options) })
  },
  logout: () => http.post('/api/v1/auth/logout'),
  switchOrganization: (organization: string) =>
    http.post<LoginResult>('/api/v1/auth/switch-organization', { organization }),
}

/**
 * Accepts only addresses on this site as the place to continue. Anything else could send a person
 * who just signed in to a look-alike page.
 */
export function safeContinue(target: string | null): string {
  if (!target) return '/'
  try {
    const url = new URL(target, window.location.origin)
    if (url.origin !== window.location.origin || !target.startsWith('/')) return '/'
    return url.pathname + url.search + url.hash
  } catch {
    return '/'
  }
}

/** The OAuth endpoints belong to the server, so reaching them takes a real page load. */
export const servedByBackend = (path: string) => /^\/(oauth2|connect|api)\//.test(path)
