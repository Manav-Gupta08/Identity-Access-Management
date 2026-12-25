import { useSuspenseQuery } from '@tanstack/react-query'
import { clsx } from 'clsx'
import {
  AppWindow,
  Building2,
  Check,
  ChevronsUpDown,
  CircleUser,
  CodeXml,
  KeyRound,
  LayoutDashboard,
  LogOut,
  type LucideIcon,
  Menu as MenuIcon,
  MonitorSmartphone,
  Plus,
  ScrollText,
  Settings,
  ShieldCheck,
  Users,
  X,
} from 'lucide-react'
import { lazy, Suspense, useEffect, useState } from 'react'
import {
  Navigate,
  NavLink,
  Outlet,
  ScrollRestoration,
  useLocation,
  useNavigation,
} from 'react-router'
import { Avatar } from '@/components/Badge'
import { IconButton } from '@/components/Button'
import { Spinner } from '@/components/Feedback'
import { Menu } from '@/components/Menu'
import { useAction } from '@/hooks/useAction'
import { useCan, useEnter, useSession } from '@/hooks/useSession'
import { auth, sessionQuery } from '@/services/session'
import { ThemeButton } from './AuthLayout'
import { Logo } from './Logo'

// Rarely used, and the only thing here that needs the form and validation libraries.
const NewOrganizationDialog = lazy(async () => ({
  default: (await import('@/features/organizations/NewOrganizationDialog')).NewOrganizationDialog,
}))

interface NavItem {
  to: string
  label: string
  icon: LucideIcon
  permission?: string
}

const sections: { label?: string; items: NavItem[] }[] = [
  {
    items: [
      { to: '/', label: 'Dashboard', icon: LayoutDashboard, permission: 'organization.read' },
    ],
  },
  {
    label: 'Access',
    items: [
      { to: '/users', label: 'Users', icon: Users, permission: 'users.read' },
      {
        to: '/applications',
        label: 'Applications',
        icon: AppWindow,
        permission: 'applications.read',
      },
      { to: '/roles', label: 'Roles and permissions', icon: KeyRound, permission: 'roles.read' },
      { to: '/policies', label: 'Access policies', icon: ScrollText, permission: 'policies.read' },
    ],
  },
  {
    label: 'Security',
    items: [
      { to: '/security', label: 'Security center', icon: ShieldCheck, permission: 'audit.read' },
      { to: '/sessions', label: 'Sessions', icon: MonitorSmartphone, permission: 'sessions.read' },
    ],
  },
  {
    label: 'Organization',
    items: [
      { to: '/settings', label: 'Settings', icon: Settings, permission: 'organization.read' },
      { to: '/developers', label: 'Developers', icon: CodeXml },
      { to: '/account', label: 'My account', icon: CircleUser },
    ],
  },
]

function Navigation() {
  const can = useCan()
  return (
    <nav aria-label="Main" className="flex-1 overflow-y-auto px-3 py-2">
      {sections.map(({ label, items }) => {
        const visible = items.filter(({ permission }) => !permission || can(permission))
        if (visible.length === 0) return null
        return (
          <div key={label ?? 'start'} className="mb-4">
            {label && <p className="px-2.5 pb-1.5 text-xs font-medium text-muted">{label}</p>}
            <ul className="grid gap-0.5">
              {visible.map(({ to, label: name, icon: Icon }) => (
                <li key={to}>
                  <NavLink
                    to={to}
                    end={to === '/'}
                    className={({ isActive }) =>
                      clsx(
                        'flex items-center gap-2.5 rounded-md px-2.5 py-2 transition-colors',
                        isActive
                          ? 'bg-hover font-medium text-text'
                          : 'text-muted hover:bg-elevated hover:text-text',
                      )
                    }
                  >
                    {({ isActive }) => (
                      <>
                        <Icon
                          className={clsx('size-4 shrink-0', isActive && 'text-primary-text')}
                          aria-hidden
                        />
                        {name}
                      </>
                    )}
                  </NavLink>
                </li>
              ))}
            </ul>
          </div>
        )
      })}
    </nav>
  )
}

function OrganizationSwitcher() {
  const { organization, organizations, registrationEnabled } = useSession()
  const [creating, setCreating] = useState(false)
  const enter = useEnter()
  const change = useAction({
    run: auth.switchOrganization,
    onDone: () => void enter('/'),
  })
  return (
    <>
      <Menu
        align="left"
        trigger={(props) => (
          <button
            type="button"
            {...props}
            aria-label={`Organization: ${organization.name}. Switch organization`}
            className="flex w-full items-center gap-2.5 rounded-md border border-line bg-elevated px-2.5 py-2 text-left hover:bg-hover"
          >
            <Building2 className="size-4 shrink-0 text-muted" aria-hidden />
            <span className="min-w-0 flex-1 truncate font-medium">{organization.name}</span>
            <ChevronsUpDown className="size-4 shrink-0 text-muted" aria-hidden />
          </button>
        )}
        items={[
          ...organizations.map((other) => ({
            label: other.name,
            icon: other.id === organization.id ? Check : Building2,
            disabled: other.id === organization.id || change.isPending,
            onSelect: () => change.mutate(other.slug),
          })),
          ...(registrationEnabled
            ? [{ label: 'New organization', icon: Plus, onSelect: () => setCreating(true) }]
            : []),
        ]}
      />
      {creating && (
        <Suspense fallback={null}>
          <NewOrganizationDialog onClose={() => setCreating(false)} />
        </Suspense>
      )}
    </>
  )
}

function Sidebar() {
  const { user } = useSession()
  const logout = useAction({
    run: auth.logout,
    // A real page load leaves nothing of this person in memory for whoever uses the browser next.
    onDone: () => window.location.assign('/login'),
  })
  return (
    <>
      <div className="px-5 pt-5 pb-4">
        <Logo />
      </div>
      <div className="px-3 pb-3">
        <OrganizationSwitcher />
      </div>
      <Navigation />
      <div className="flex items-center gap-1 border-t border-line p-3">
        <div className="flex min-w-0 flex-1 items-center gap-2.5 pl-1">
          <Avatar name={user.displayName} />
          <span className="min-w-0">
            <span className="block truncate text-[13px] font-medium">{user.displayName}</span>
            <span className="block truncate text-xs text-muted">{user.email}</span>
          </span>
        </div>
        <ThemeButton />
        <IconButton
          icon={LogOut}
          label="Sign out"
          disabled={logout.isPending}
          onClick={() => logout.mutate()}
        />
      </div>
    </>
  )
}

/** Navigation on small screens, as a panel over the page. */
function MobileNavigation() {
  const { pathname } = useLocation()
  // Remembers where it was opened, so following a link closes it.
  const [openedAt, setOpenedAt] = useState<string>()
  const open = openedAt === pathname
  useEffect(() => {
    if (!open) return
    const onKey = (event: KeyboardEvent) => event.key === 'Escape' && setOpenedAt(undefined)
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [open])
  return (
    <>
      <header className="sticky top-0 z-20 flex items-center justify-between border-b border-line bg-surface px-4 py-2.5 lg:hidden">
        <Logo />
        <IconButton
          icon={open ? X : MenuIcon}
          label={open ? 'Close navigation' : 'Open navigation'}
          aria-expanded={open}
          onClick={() => setOpenedAt(open ? undefined : pathname)}
        />
      </header>
      {open && (
        <div className="fixed inset-x-0 top-[57px] bottom-0 z-20 flex flex-col bg-surface lg:hidden">
          <Sidebar />
        </div>
      )}
    </>
  )
}

function Frame() {
  const { requiredActions } = useSession()
  const { pathname } = useLocation()
  const loading = useNavigation().state === 'loading'

  if (requiredActions.length > 0 && pathname !== '/account/security') {
    return <Navigate to="/account/security" replace />
  }
  return (
    <div className="lg:grid lg:grid-cols-[16rem_minmax(0,1fr)]">
      <a
        href="#content"
        className="sr-only z-50 rounded-md bg-primary-fill px-3 py-2 text-white focus:not-sr-only focus:fixed focus:top-3 focus:left-3"
      >
        Skip to content
      </a>
      <aside className="sticky top-0 hidden h-dvh flex-col border-r border-line bg-surface lg:flex">
        <Sidebar />
      </aside>
      <MobileNavigation />
      <ScrollRestoration />
      <main
        id="content"
        tabIndex={-1}
        aria-busy={loading}
        className="min-h-dvh min-w-0 px-4 py-6 outline-none sm:px-8 sm:py-8"
      >
        <div className={clsx('mx-auto max-w-6xl transition-opacity', loading && 'opacity-60')}>
          <Suspense fallback={<Spinner />}>
            <Outlet />
          </Suspense>
        </div>
      </main>
    </div>
  )
}

export function AppLayout() {
  return (
    <Suspense fallback={<Spinner />}>
      <SignedIn />
    </Suspense>
  )
}

function SignedIn() {
  const { data: session } = useSuspenseQuery(sessionQuery)
  const { pathname, search } = useLocation()
  if (!session.authenticated) {
    const here = pathname + search
    const target = here === '/' ? '/login' : `/login?continue=${encodeURIComponent(here)}`
    return <Navigate to={target} replace />
  }
  return <Frame />
}
