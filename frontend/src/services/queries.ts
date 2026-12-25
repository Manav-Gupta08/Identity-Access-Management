import { infiniteQueryOptions, keepPreviousData, queryOptions } from '@tanstack/react-query'
import { http, type Query } from './http'
import type {
  AccessPolicy,
  Application,
  AuditEvent,
  AuthenticationEvent,
  ConnectedApplication,
  CursorPage,
  DashboardOverview,
  FactorOverview,
  Invitation,
  Member,
  OAuthClient,
  OrganizationDetails,
  Page,
  Permission,
  Profile,
  ProviderMetadata,
  Role,
  RoleMember,
  SecurityOverview,
  SecurityPolicy,
  SecurityWindow,
  UserSession,
} from './types'

const api = '/api/v1'

/** A plain cached read. */
const read = <T>(queryKey: readonly unknown[], path: string, query?: Query) =>
  queryOptions({
    queryKey,
    queryFn: ({ signal }) => http.get<T>(api + path, query, signal),
  })

/** A read whose parameters change while it is on screen, so the previous result stays visible. */
const filtered = <T>(queryKey: readonly unknown[], path: string, query: Query) =>
  queryOptions({ ...read<T>([...queryKey, query], path, query), placeholderData: keepPreviousData })

/** A long history that is loaded a page at a time. */
const history = <T>(queryKey: readonly unknown[], path: string, query: Query = {}) =>
  infiniteQueryOptions({
    queryKey: [...queryKey, query],
    queryFn: ({ pageParam, signal }) =>
      http.get<CursorPage<T>>(api + path, { ...query, cursor: pageParam }, signal),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (last) => last.nextCursor,
    placeholderData: keepPreviousData,
  })

export const queries = {
  dashboard: read<DashboardOverview>(['dashboard'], '/dashboard'),
  security: (window: SecurityWindow) =>
    filtered<SecurityOverview>(['security'], '/dashboard/security', { window }),

  members: (query: Query) => filtered<Page<Member>>(['members', 'list'], '/users', query),
  member: (id: string) => read<Member>(['members', id], `/users/${id}`),
  memberSessions: (id: string) => read<UserSession[]>(['sessions', id], `/users/${id}/sessions`),
  memberActivity: (id: string) =>
    history<AuditEvent>(['members', id, 'activity'], `/users/${id}/activity`),
  invitations: read<Invitation[]>(['invitations'], '/invitations'),

  roles: read<Role[]>(['roles', 'all'], '/roles'),
  applicationRoles: (applicationId: string) =>
    read<Role[]>(['roles', applicationId], '/roles', { applicationId }),
  roleMembers: (id: string) => read<RoleMember[]>(['roles', 'members', id], `/roles/${id}/members`),
  permissions: (applicationId?: string) =>
    read<Permission[]>(['permissions', applicationId ?? 'platform'], '/permissions', {
      applicationId,
    }),

  applications: (query: Query) =>
    filtered<Page<Application>>(['applications', 'list'], '/applications', query),
  application: (id: string) => read<Application>(['applications', id], `/applications/${id}`),
  clients: (id: string) =>
    read<OAuthClient[]>(['applications', id, 'clients'], `/applications/${id}/clients`),

  policies: read<AccessPolicy[]>(['policies'], '/access-policies'),
  vocabulary: queryOptions({
    ...read<{ attributes: string[]; operators: string[] }>(
      ['policy-vocabulary'],
      '/access-policies/vocabulary',
    ),
    staleTime: Infinity,
  }),

  sessions: (query: Query) => filtered<Page<UserSession>>(['sessions', 'list'], '/sessions', query),
  auditEvents: (query: Query) => history<AuditEvent>(['audit'], '/audit-events', query),
  signIns: (query: Query) =>
    history<AuthenticationEvent>(['sign-ins'], '/authentication-events', query),

  organization: read<OrganizationDetails>(['organization'], '/organization'),
  securityPolicy: read<SecurityPolicy>(['security-policy'], '/security-policy'),

  profile: read<Profile>(['me', 'profile'], '/me'),
  factors: read<FactorOverview>(['me', 'factors'], '/me/mfa'),
  mySessions: read<UserSession[]>(['me', 'sessions'], '/me/sessions'),
  myApplications: read<ConnectedApplication[]>(['me', 'applications'], '/me/applications'),
  mySignIns: history<AuthenticationEvent>(['me', 'sign-ins'], '/me/sign-ins'),

  provider: queryOptions({
    queryKey: ['provider-metadata'],
    queryFn: () => http.get<ProviderMetadata>('/.well-known/openid-configuration'),
    staleTime: Infinity,
  }),
}
