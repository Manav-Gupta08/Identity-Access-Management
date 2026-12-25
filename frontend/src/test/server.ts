import { http, HttpResponse, type JsonBodyType } from 'msw'
import { setupServer } from 'msw/node'
import type { ActiveSession, AnonymousSession } from '@/services/types'

export const anonymous: AnonymousSession = { authenticated: false, registrationEnabled: true }

export const everything = [
  'organization.read',
  'organization.update',
  'users.read',
  'users.create',
  'users.invite',
  'users.update',
  'users.disable',
  'roles.read',
  'roles.manage',
  'roles.assign',
  'applications.read',
  'applications.create',
  'applications.manage',
  'sessions.read',
  'sessions.revoke',
  'audit.read',
  'audit.export',
  'policies.read',
  'policies.manage',
]

const acme = { id: 'org-1', name: 'Acme', slug: 'acme' }

/** A signed-in session holding the given permissions. */
export const signedIn = (
  permissions: string[] = everything,
  changes: Partial<ActiveSession> = {},
): ActiveSession => ({
  authenticated: true,
  registrationEnabled: true,
  sessionId: 'session-1',
  user: { id: 'user-1', email: 'ada@acme.test', displayName: 'Ada Lovelace' },
  organization: acme,
  organizations: [acme],
  roles: ['OWNER'],
  permissions,
  assuranceLevel: 1,
  requiredActions: [],
  ...changes,
})

export const problem = (status: number, code: string, detail: string, more: object = {}) =>
  HttpResponse.json(
    { status, code, detail, ...more },
    { status, headers: { 'Content-Type': 'application/problem+json' } },
  )

/** Answers one endpoint of the management API for the rest of the test. */
export function answer(
  method: 'get' | 'post' | 'put' | 'patch' | 'delete',
  path: string,
  body: JsonBodyType | ((request: Request) => Response | Promise<Response>),
) {
  server.use(
    http[method](`*/api/v1${path}`, ({ request }) =>
      typeof body === 'function' ? body(request) : HttpResponse.json(body),
    ),
  )
}

/** Changes what the session endpoint reports, including for later requests. */
export function serveSession(initial: ActiveSession | AnonymousSession) {
  let current = initial
  server.use(
    http.get('*/api/v1/auth/session', () => {
      document.cookie = 'XSRF-TOKEN=csrf-1; path=/'
      return HttpResponse.json(current)
    }),
  )
  return {
    set: (next: ActiveSession | AnonymousSession) => {
      current = next
    },
  }
}

export const server = setupServer()
