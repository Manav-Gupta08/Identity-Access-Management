import { useQuery } from '@tanstack/react-query'
import { ArrowRight, AppWindow, ShieldAlert, UserPlus } from 'lucide-react'
import { Link, Navigate } from 'react-router'
import { ButtonLink } from '@/components/Button'
import { SignInChart } from '@/components/charts/SignInChart'
import { Meter, StatRow, StatTile } from '@/components/charts/StatTile'
import { EventList } from '@/components/EventList'
import { ErrorState, Skeleton } from '@/components/Feedback'
import { PageHeader, Panel } from '@/components/Panel'
import { useCan, useSession } from '@/hooks/useSession'
import { count, plural } from '@/services/format'
import { queries } from '@/services/queries'

export function DashboardPage() {
  const can = useCan()
  // People without administrative duties start with the applications they can open.
  if (!can('organization.read')) return <Navigate to="/account/applications" replace />
  return <Dashboard />
}

function Dashboard() {
  const can = useCan()
  const { organization } = useSession()
  const { data, error, refetch } = useQuery({ ...queries.dashboard, refetchInterval: 60_000 })
  const header = (
    <PageHeader
      title={organization.name}
      description="Members, sign-ins and security events of this organization."
      actions={
        <>
          {can('users.invite') && (
            <ButtonLink to="/users/invitations?new" icon={UserPlus}>
              Invite people
            </ButtonLink>
          )}
          {can('applications.create') && (
            <ButtonLink to="/applications?new" icon={AppWindow} variant="primary">
              Register application
            </ButtonLink>
          )}
        </>
      }
    />
  )
  if (error && !data) {
    return (
      <>
        {header}
        <ErrorState error={error} retry={() => void refetch()} />
      </>
    )
  }
  if (!data) {
    return (
      <>
        {header}
        <div className="grid gap-6" aria-busy>
          <Skeleton className="h-26" />
          <Skeleton className="h-72" />
        </div>
      </>
    )
  }

  const { counts, signIns, recentSecurityEvents } = data
  const succeeded = signIns.reduce((sum, bucket) => sum + bucket.succeeded, 0)
  const failed = signIns.reduce((sum, bucket) => sum + bucket.failed, 0)
  const inactive = counts.totalMembers - counts.activeMembers
  return (
    <>
      {header}
      <div className="grid gap-6">
        <StatRow>
          <StatTile
            label="Active members"
            value={count(counts.activeMembers)}
            detail={inactive > 0 ? `${count(inactive)} not active` : 'Everyone is active'}
            to={can('users.read') && '/users'}
          />
          <StatTile
            label="Pending invitations"
            value={count(counts.pendingInvitations)}
            to={can('users.read') && '/users/invitations'}
          />
          <StatTile
            label="Applications"
            value={count(counts.applications)}
            detail={`${count(counts.enabledApplications)} enabled`}
            to={can('applications.read') && '/applications'}
          />
          <StatTile
            label="Active sessions"
            value={count(counts.activeSessions)}
            to={can('sessions.read') && '/sessions'}
          />
        </StatRow>

        <Panel
          title="Sign-ins"
          description={`Last 7 days: ${plural(succeeded, 'successful sign-in')}, ${count(failed)} failed`}
        >
          <SignInChart buckets={signIns} />
        </Panel>

        <div className="grid items-start gap-6 lg:grid-cols-3">
          <Panel
            title="Recent security events"
            className="lg:col-span-2"
            flush
            actions={
              can('audit.read') && (
                <Link
                  to="/security"
                  className="inline-flex items-center gap-1 text-[13px] font-medium text-primary-text hover:underline"
                >
                  Security center <ArrowRight className="size-3.5" aria-hidden />
                </Link>
              )
            }
          >
            <EventList events={recentSecurityEvents} empty="No security events recorded" />
          </Panel>
          <Panel title="Multi-factor adoption">
            <p className="text-2xl font-semibold tracking-tight">
              {counts.activeMembers === 0
                ? '0%'
                : `${Math.round((counts.membersWithMfa / counts.activeMembers) * 100)}%`}
            </p>
            <p className="mt-0.5 mb-3 text-[13px] text-muted">
              {count(counts.membersWithMfa)} of {plural(counts.activeMembers, 'active member')}
            </p>
            <Meter
              label="Active members with a second factor"
              value={counts.membersWithMfa}
              total={counts.activeMembers}
            />
            {counts.membersWithMfa < counts.activeMembers && can('users.read') && (
              <p className="mt-4 flex gap-2 text-[13px] text-muted">
                <ShieldAlert className="mt-px size-4 shrink-0 text-warning" aria-hidden />
                <span>
                  <Link
                    to="/users?mfa=false&status=ACTIVE"
                    className="font-medium text-primary-text hover:underline"
                  >
                    See who has none
                  </Link>
                  , or require it under Settings.
                </span>
              </p>
            )}
          </Panel>
        </div>
      </div>
    </>
  )
}
