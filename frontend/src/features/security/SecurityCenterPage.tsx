import { useQuery } from '@tanstack/react-query'
import { clsx } from 'clsx'
import { BarList } from '@/components/charts/BarList'
import { SignInChart } from '@/components/charts/SignInChart'
import { StatRow, StatTile } from '@/components/charts/StatTile'
import { EventList } from '@/components/EventList'
import { ErrorState, Skeleton } from '@/components/Feedback'
import { FilterSelect } from '@/components/FilterBar'
import { Panel } from '@/components/Panel'
import { useFilters } from '@/hooks/useFilters'
import { useCan } from '@/hooks/useSession'
import { count, humanize } from '@/services/format'
import { queries } from '@/services/queries'
import type { SecurityWindow } from '@/services/types'
import { SecurityHeader } from './SecurityTabs'

const windows: [SecurityWindow, string][] = [
  ['DAY', 'Last 24 hours'],
  ['WEEK', 'Last 7 days'],
  ['MONTH', 'Last 30 days'],
]

const methodLabels: Record<string, string> = {
  PASSWORD: 'Password',
  TOTP: 'Authenticator app',
  RECOVERY_CODE: 'Recovery code',
  PASSKEY: 'Passkey',
}

export function SecurityCenterPage() {
  const can = useCan()
  const { get, set } = useFilters()
  const window = windows.find(([key]) => key === get('window'))?.[0] ?? 'WEEK'
  const { data, error, refetch, isPlaceholderData } = useQuery({
    ...queries.security(window),
    refetchInterval: 60_000,
  })
  return (
    <>
      <SecurityHeader />
      <div className="mb-6">
        <FilterSelect
          label="Period"
          value={window}
          onChange={(value) => set({ window: value })}
          options={windows}
        />
      </div>
      {error && !data && <ErrorState error={error} retry={() => void refetch()} />}
      {!data && !error && (
        <div className="grid gap-6" aria-busy>
          <Skeleton className="h-26" />
          <Skeleton className="h-72" />
        </div>
      )}
      {data && (
        <div className={clsx('grid gap-6 transition-opacity', isPlaceholderData && 'opacity-60')}>
          <StatRow>
            <StatTile
              label="Failed sign-ins"
              value={count(data.signIns.reduce((sum, bucket) => sum + bucket.failed, 0))}
              to="/security/sign-ins?result=FAILURE"
            />
            <StatTile
              label="Suspicious events"
              value={count(data.suspiciousEvents)}
              to="/security/audit?category=SECURITY"
            />
            <StatTile
              label="Lockouts"
              value={count(data.lockouts)}
              detail={
                data.lockedAccounts > 0
                  ? `${count(data.lockedAccounts)} locked right now`
                  : 'None locked right now'
              }
            />
            <StatTile
              label="Active sessions"
              value={count(data.activeSessions)}
              detail="Right now"
              to={can('sessions.read') && '/sessions'}
            />
          </StatRow>
          <Panel title="Sign-ins">
            <SignInChart buckets={data.signIns} />
          </Panel>
          <div className="grid items-start gap-6 lg:grid-cols-3">
            <Panel title="Why sign-ins failed">
              <BarList
                label="Reasons for failed sign-ins"
                items={data.failureReasons}
                format={humanize}
                empty="No failures in this period."
              />
            </Panel>
            <Panel title="Where failures came from">
              <BarList
                label="Addresses of failed sign-ins"
                items={data.failureSources}
                empty="No failures in this period."
              />
            </Panel>
            <Panel title="How people signed in">
              <BarList
                label="Methods of successful sign-ins"
                items={data.signInMethods}
                format={(name) => methodLabels[name] ?? humanize(name)}
                empty="No sign-ins in this period."
              />
            </Panel>
          </div>
          <div className="grid items-start gap-6 lg:grid-cols-2">
            <Panel title="Suspicious activity" flush>
              <EventList events={data.suspicious} empty="Nothing suspicious in this period" />
            </Panel>
            <Panel title="Administrative changes" flush>
              <EventList
                events={data.administrativeChanges}
                empty="No administrative changes in this period"
              />
            </Panel>
          </div>
        </div>
      )}
    </>
  )
}
