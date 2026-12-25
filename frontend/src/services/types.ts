/** Shapes returned by the management API. Absent values are omitted from the JSON. */

export type AuthMethod = 'PASSWORD' | 'TOTP' | 'RECOVERY_CODE' | 'PASSKEY'
export type RequiredAction = 'ENROLL_MFA' | 'CHANGE_PASSWORD'

export interface OrganizationSummary {
  id: string
  name: string
  slug: string
}

export interface AnonymousSession {
  authenticated: false
  registrationEnabled: boolean
}

export interface ActiveSession {
  authenticated: true
  registrationEnabled: boolean
  sessionId: string
  user: { id: string; email: string; displayName: string }
  organization: OrganizationSummary
  organizations: OrganizationSummary[]
  roles: string[]
  permissions: string[]
  assuranceLevel: number
  requiredActions: RequiredAction[]
  stepUpValidUntil?: string
}

export type SessionState = AnonymousSession | ActiveSession

export interface LoginResult {
  status: 'AUTHENTICATED' | 'CHALLENGE_REQUIRED'
  methods?: AuthMethod[]
}

export interface LoginInfo {
  name: string
  slug: string
  selfRegistration: boolean
  passwordAllowed: boolean
  passkeyAllowed: boolean
}

export interface InvitationPreview {
  organizationName: string
  organizationSlug: string
  email: string
  accountExists: boolean
}

export interface Page<T> {
  items: T[]
  page: number
  size: number
  total: number
}

export interface CursorPage<T> {
  items: T[]
  nextCursor?: string
}

export type MemberStatus = 'ACTIVE' | 'PENDING' | 'SUSPENDED' | 'DEACTIVATED'

export interface RoleRef {
  id: string
  key: string
  name: string
  applicationId?: string
  applicationName?: string
}

export interface Member {
  id: string
  email: string
  displayName: string
  status: MemberStatus
  locked: boolean
  mfaEnabled: boolean
  jobTitle?: string
  department?: string
  attributes: Record<string, string>
  roles: RoleRef[]
  lastLoginAt?: string
  createdAt: string
}

export interface Invitation {
  id: string
  email: string
  status: string
  roles: string[]
  invitedBy?: string
  expiresAt: string
  createdAt: string
}

export interface Role {
  id: string
  key: string
  name: string
  description?: string
  builtIn: boolean
  applicationId?: string
  applicationName?: string
  parentRoleId?: string
  parentRoleName?: string
  permissions: string[]
  inheritedPermissions: string[]
  memberCount: number
  version: number
}

export interface RoleMember {
  userId: string
  email: string
  displayName: string
  status: MemberStatus
}

export interface Permission {
  key: string
  description: string
  category: string
}

export type ApplicationType = 'WEB' | 'SPA' | 'NATIVE' | 'MACHINE'

export interface ApplicationSettings {
  name: string
  description?: string
  launchUrl?: string
  audience?: string
  assignmentRequired: boolean
  requiredAssuranceLevel: number
  allowedAuthMethods: AuthMethod[]
}

export interface Application extends ApplicationSettings {
  id: string
  type: ApplicationType
  status: 'ACTIVE' | 'DISABLED'
  clientCount: number
  assignedMemberCount: number
  createdAt: string
  updatedAt: string
  version: number
}

export type ClientAuthMethod = 'client_secret_basic' | 'client_secret_post' | 'none'

export interface ClientSettings {
  name: string
  authMethod: ClientAuthMethod
  scopes: string[]
  redirectUris: string[]
  postLogoutRedirectUris: string[]
  requireConsent: boolean
  accessTokenTtlSeconds: number
  refreshTokenTtlSeconds: number
}

export interface OAuthClient extends ClientSettings {
  id: string
  clientId: string
  type: 'CONFIDENTIAL' | 'PUBLIC'
  secretHint?: string
  secretRotatedAt?: string
  grantTypes: string[]
  status: string
  lastUsedAt?: string
  createdAt: string
  version: number
}

export interface IssuedClient {
  client: OAuthClient
  clientSecret?: string
}

export interface UserSession {
  id: string
  userId: string
  userEmail: string
  userDisplayName: string
  organizationId?: string
  organizationName?: string
  current: boolean
  assuranceLevel: number
  authMethods: AuthMethod[]
  ipAddress?: string
  browser?: string
  operatingSystem?: string
  userAgent?: string
  createdAt: string
  lastActiveAt: string
  expiresAt: string
}

export type Severity = 'INFO' | 'WARNING' | 'CRITICAL'
export type EventResult = 'SUCCESS' | 'FAILURE'

export interface AuditEvent {
  id: string
  occurredAt: string
  category: string
  type: string
  result: EventResult
  severity: Severity
  actorType: string
  actorId?: string
  actor?: string
  targetType?: string
  targetId?: string
  target?: string
  ipAddress?: string
  userAgent?: string
  correlationId?: string
  metadata?: Record<string, unknown>
}

export interface AuthenticationEvent {
  id: string
  occurredAt: string
  type: string
  result: EventResult
  reason?: string
  method?: string
  userId?: string
  user?: string
  ipAddress?: string
  userAgent?: string
}

export interface SignInBucket {
  start: string
  succeeded: number
  failed: number
}

export interface Share {
  label: string
  count: number
}

export interface DashboardOverview {
  counts: {
    totalMembers: number
    activeMembers: number
    pendingInvitations: number
    applications: number
    enabledApplications: number
    activeSessions: number
    membersWithMfa: number
  }
  signIns: SignInBucket[]
  recentSecurityEvents: AuditEvent[]
}

export type SecurityWindow = 'DAY' | 'WEEK' | 'MONTH'

export interface SecurityOverview {
  signIns: SignInBucket[]
  failureReasons: Share[]
  failureSources: Share[]
  signInMethods: Share[]
  activeSessions: number
  lockouts: number
  lockedAccounts: number
  suspiciousEvents: number
  activeMembers: number
  membersWithMfa: number
  suspicious: AuditEvent[]
  administrativeChanges: AuditEvent[]
}

export interface Condition {
  all?: Condition[]
  any?: Condition[]
  not?: Condition
  attribute?: string
  operator?: string
  value?: unknown
}

export interface AccessPolicyInput {
  name: string
  description?: string
  effect: 'ALLOW' | 'DENY'
  applicationId?: string
  actions: string[]
  conditions: Condition
  enabled: boolean
}

export interface AccessPolicy extends AccessPolicyInput {
  id: string
  applicationName?: string
  createdAt: string
  updatedAt: string
  version: number
}

export interface AccessOutcome {
  allowed: boolean
  decidingPolicy?: string
  checks: { name: string; passed: boolean }[]
}

export type MfaRequirement = 'OPTIONAL' | 'ADMINISTRATORS' | 'EVERYONE'

export interface SecurityPolicy {
  passwordMinLength: number
  passwordHistoryCount: number
  passwordMaxAgeDays?: number
  passwordBlocklist: string[]
  mfaRequirement: MfaRequirement
  allowedAuthMethods: ('PASSWORD' | 'PASSKEY')[]
  sessionLifetimeMinutes: number
  idleTimeoutMinutes: number
  maxFailedLogins: number
  lockoutMinutes: number
  stepUpWindowMinutes: number
  allowedScopes: string[]
  selfRegistrationEnabled: boolean
  allowedEmailDomains: string[]
  invitationExpiryHours: number
  inactiveUserSuspendDays?: number
  auditRetentionDays: number
  version: number
}

export interface OrganizationDetails extends OrganizationSummary {
  status: string
  memberCount: number
  applicationCount: number
  createdAt: string
}

export interface Profile {
  id: string
  email: string
  displayName: string
  jobTitle?: string
  department?: string
  mfaEnabled: boolean
  passwordChangedAt?: string
  createdAt: string
}

export interface Passkey {
  id: string
  label: string
  synced: boolean
  createdAt: string
  lastUsedAt?: string
}

export interface FactorOverview {
  totpEnabled: boolean
  recoveryCodesRemaining: number
  passkeys: Passkey[]
}

export interface ConnectedApplication {
  id: string
  name: string
  description?: string
  launchUrl?: string
  accessible: boolean
  stepUpNeeded: boolean
  roles: string[]
  sharedScopes: string[]
  connectedAt?: string
}

export interface ConsentRequest {
  applicationName: string
  description?: string
  organizationName: string
  scopes: string[]
  approved: string[]
}

export interface ProviderMetadata {
  issuer: string
  authorization_endpoint: string
  token_endpoint: string
  jwks_uri: string
  userinfo_endpoint?: string
  end_session_endpoint?: string
  revocation_endpoint?: string
  introspection_endpoint?: string
  grant_types_supported?: string[]
  scopes_supported?: string[]
  code_challenge_methods_supported?: string[]
  id_token_signing_alg_values_supported?: string[]
  token_endpoint_auth_methods_supported?: string[]
  [key: string]: unknown
}
