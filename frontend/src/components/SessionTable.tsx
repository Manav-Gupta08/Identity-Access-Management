import { MonitorSmartphone } from 'lucide-react'
import { humanize } from '@/services/format'
import type { UserSession } from '@/services/types'
import { Tag } from './Badge'
import { Button } from './Button'
import { EmptyState } from './Feedback'
import { type Column, Table } from './Table'
import { Time } from './Time'

export const describeDevice = (session: UserSession) =>
  [session.browser, session.operatingSystem].filter(Boolean).join(' on ') || 'Unknown device'

/** Sessions of one person or of everyone, with an action to end each. */
export function SessionTable({
  rows,
  error,
  retry,
  stale,
  person,
  onRevoke,
  revoking,
  empty = 'No active sessions',
}: {
  rows: UserSession[] | undefined
  error?: unknown
  retry?: () => void
  stale?: boolean
  /** Adds a column naming whose session it is. */
  person?: Column<UserSession>
  onRevoke?: ((session: UserSession) => void) | undefined
  revoking?: string | undefined
  empty?: string
}) {
  return (
    <Table
      label="Sessions"
      rows={rows}
      rowKey={(session) => session.id}
      error={error}
      {...(retry && { retry })}
      {...(stale !== undefined && { stale })}
      columns={[
        ...(person ? [person] : []),
        {
          header: 'Device',
          cell: (session) => (
            <span className="flex flex-wrap items-center gap-2">
              {describeDevice(session)}
              {session.current && <Tag>This session</Tag>}
            </span>
          ),
        },
        {
          header: 'Address',
          className: 'hidden sm:table-cell',
          cell: (session) => (
            <span className="font-mono text-[13px]">{session.ipAddress ?? 'Unknown'}</span>
          ),
        },
        {
          header: 'Signed in with',
          className: 'hidden lg:table-cell',
          cell: (session) => session.authMethods.map(humanize).join(' and '),
        },
        { header: 'Active', cell: (session) => <Time at={session.lastActiveAt} /> },
        {
          header: 'Started',
          className: 'hidden xl:table-cell',
          cell: (session) => <Time at={session.createdAt} />,
        },
        ...(onRevoke
          ? [
              {
                header: 'Actions',
                quiet: true,
                cell: (session: UserSession) => (
                  <span className="flex justify-end">
                    <Button
                      size="sm"
                      variant="ghost"
                      busy={revoking === session.id}
                      onClick={() => onRevoke(session)}
                    >
                      {session.current ? 'Sign out' : 'Revoke'}
                    </Button>
                  </span>
                ),
              },
            ]
          : []),
      ]}
      empty={<EmptyState icon={MonitorSmartphone} title={empty} />}
    />
  )
}
