import type { ComponentType } from 'react'
import { createBrowserRouter, type RouteObject } from 'react-router'
import { Spinner } from '@/components/Feedback'
import { AppLayout } from '@/layouts/AppLayout'
import { AuthLayout } from '@/layouts/AuthLayout'
import { CrashPage, NotFoundPage } from '@/layouts/StatusPages'
import { guarded } from './guarded'

type Load = () => Promise<ComponentType>

/** A screen whose code is fetched when it is first visited, optionally behind a permission. */
const page = (path: string, load: Load, permission?: string): RouteObject => ({
  path,
  lazy: async () => {
    const Page = await load()
    return { Component: permission ? guarded(Page, permission) : Page }
  },
})

const signIn = () => import('@/features/auth/LoginPage')
const register = () => import('@/features/auth/RegisterPage')
const recovery = () => import('@/features/auth/RecoveryPages')
const links = () => import('@/features/auth/LinkPages')
const consent = () => import('@/features/auth/AuthorizationPages')
const users = () => import('@/features/users/UsersPage')
const user = () => import('@/features/users/UserPage')
const applications = () => import('@/features/applications/ApplicationsPage')
const application = () => import('@/features/applications/ApplicationPage')
const roles = () => import('@/features/roles/RolesPage')
const policies = () => import('@/features/security/PoliciesPage')
const settings = () => import('@/features/settings/SettingsPages')
const account = () => import('@/features/account/AccountPages')
const developer = () => import('@/features/developer/DeveloperPage')

export const routes: RouteObject[] = [
  {
    errorElement: <CrashPage />,
    HydrateFallback: Spinner,
    children: [
      {
        Component: AuthLayout,
        children: [
          page('/login', async () => (await signIn()).LoginPage),
          page('/register', async () => (await register()).RegisterPage),
          page('/register/member', async () => (await register()).RegisterMemberPage),
          page('/forgot-password', async () => (await recovery()).ForgotPasswordPage),
          page('/reset-password', async () => (await recovery()).ResetPasswordPage),
          page('/verify-email', async () => (await links()).VerifyEmailPage),
          page('/invitation', async () => (await links()).InvitationPage),
          page('/step-up', async () => (await consent()).StepUpPage),
          page('/consent', async () => (await consent()).ConsentPage),
          page('/authorization-error', async () => (await consent()).AuthorizationErrorPage),
          page('/signed-out', async () => (await consent()).SignedOutPage),
        ],
      },
      {
        Component: AppLayout,
        children: [
          page('/', async () => (await import('@/features/dashboard/DashboardPage')).DashboardPage),
          page('/users', async () => (await users()).UsersPage, 'users.read'),
          page('/users/invitations', async () => (await users()).InvitationsPage, 'users.read'),
          page('/users/:id', async () => (await user()).UserPage, 'users.read'),
          page(
            '/applications',
            async () => (await applications()).ApplicationsPage,
            'applications.read',
          ),
          page(
            '/applications/:id',
            async () => (await application()).ApplicationPage,
            'applications.read',
          ),
          page(
            '/applications/:id/:section',
            async () => (await application()).ApplicationPage,
            'applications.read',
          ),
          page('/roles', async () => (await roles()).RolesPage, 'roles.read'),
          page('/roles/:id', async () => (await roles()).RolesPage, 'roles.read'),
          page(
            '/security',
            async () => (await import('@/features/security/SecurityCenterPage')).SecurityCenterPage,
            'audit.read',
          ),
          page(
            '/security/audit',
            async () => (await import('@/features/security/AuditPage')).AuditPage,
            'audit.read',
          ),
          page(
            '/security/sign-ins',
            async () => (await import('@/features/security/SignInsPage')).SignInsPage,
            'audit.read',
          ),
          page('/policies', async () => (await policies()).PoliciesPage, 'policies.read'),
          page('/policies/test', async () => (await policies()).PolicyTestPage, 'policies.read'),
          page(
            '/sessions',
            async () => (await import('@/features/sessions/SessionsPage')).SessionsPage,
            'sessions.read',
          ),
          page(
            '/settings',
            async () => (await settings()).OrganizationSettingsPage,
            'organization.read',
          ),
          page(
            '/settings/security',
            async () => (await settings()).SecurityPolicyPage,
            'policies.read',
          ),
          page('/developers', async () => (await developer()).DeveloperPage),
          page('/developers/:section', async () => (await developer()).DeveloperPage),
          page('/account', async () => (await account()).ProfilePage),
          page('/account/security', async () => (await account()).AccountSecurityPage),
          page('/account/sessions', async () => (await account()).AccountSessionsPage),
          page('/account/applications', async () => (await account()).AccountApplicationsPage),
          page('/account/activity', async () => (await account()).AccountActivityPage),
          { path: '*', Component: NotFoundPage },
        ],
      },
    ],
  },
]

export const router = createBrowserRouter(routes)
