import { History } from 'lucide-react'
import { Link } from 'react-router'
import { humanize } from '@/services/format'
import type { AuthenticationEvent } from '@/services/types'
import { Status } from './Badge'
import { EmptyState } from './Feedback'
import { Table } from './Table'
import { Time } from './Time'

const names: Record<string, string> = {
  LOGIN: 'Sign-in',
  MFA_CHALLENGE: 'Second factor',
  STEP_UP: 'Identity confirmation',
  LOGOUT: 'Sign-out',
}

export function SignInTable({
  rows,
  error,
  retry,
  stale = false,
  people = false,
  linked = false,
}: {
  rows: AuthenticationEvent[] | undefined
  error?: unknown
  retry?: () => void
  stale?: boolean
  /** Adds a column with whose sign-in it was. */
  people?: boolean
  /** Links people to their page, for viewers who may open it. */
  linked?: boolean
}) {
  return (
    <Table
      label="Sign-in history"
      rows={rows}
      rowKey={(event) => event.id}
      error={error}
      {...(retry && { retry })}
      stale={stale}
      columns={[
        {
          header: 'Event',
          cell: (event) => (
            <>
              <Status tone={event.result === 'SUCCESS' ? 'success' : 'danger'}>
                {names[event.type] ?? humanize(event.type)}{' '}
                {event.result === 'SUCCESS' ? 'succeeded' : 'failed'}
              </Status>
              {event.reason && (
                <span className="block pl-3 text-[13px] text-muted">{humanize(event.reason)}</span>
              )}
            </>
          ),
        },
        ...(people
          ? [
              {
                header: 'Member',
                cell: (event: AuthenticationEvent) =>
                  event.userId && linked ? (
                    <Link
                      to={`/users/${event.userId}`}
                      className="block max-w-56 truncate underline-offset-4 hover:underline"
                    >
                      {event.user}
                    </Link>
                  ) : (
                    <span className="text-muted">{event.user ?? 'Unknown'}</span>
                  ),
              },
            ]
          : []),
        {
          header: 'Method',
          className: 'hidden md:table-cell',
          cell: (event) => (event.method ? humanize(event.method) : '–'),
        },
        {
          header: 'Address',
          className: 'hidden sm:table-cell',
          cell: (event) => <span className="font-mono text-[13px]">{event.ipAddress ?? '–'}</span>,
        },
        { header: 'When', cell: (event) => <Time at={event.occurredAt} /> },
      ]}
      empty={
        <EmptyState icon={History} title="No sign-ins to show">
          Try a longer period or clear a filter.
        </EmptyState>
      }
    />
  )
}
