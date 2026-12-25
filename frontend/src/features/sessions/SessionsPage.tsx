import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { ConfirmDialog } from '@/components/Dialog'
import { FilterBar } from '@/components/FilterBar'
import { PageHeader, Panel } from '@/components/Panel'
import { Search } from '@/components/Search'
import { describeDevice, SessionTable } from '@/components/SessionTable'
import { Pagination } from '@/components/Table'
import { MemberName } from '@/features/users/UsersPage'
import { useAction } from '@/hooks/useAction'
import { useFilters } from '@/hooks/useFilters'
import { useCan } from '@/hooks/useSession'
import { http } from '@/services/http'
import { messageOf } from '@/services/problems'
import { queries } from '@/services/queries'
import type { UserSession } from '@/services/types'

const SIZE = 25

export function SessionsPage() {
  const can = useCan()
  const { get, set, page } = useFilters()
  const search = get('search')
  const sessions = useQuery(queries.sessions({ search, page, size: SIZE }))
  const [ending, setEnding] = useState<UserSession>()
  const revoke = useAction({
    run: (session: UserSession) => http.delete(`/api/v1/sessions/${session.id}`),
    refresh: [['sessions'], ['dashboard'], ['session']],
    done: 'Session revoked',
    onDone: () => setEnding(undefined),
    quiet: true,
  })
  return (
    <>
      <PageHeader
        title="Sessions"
        description="Browsers currently signed in to this organization. Revoking one takes effect on its next request."
      />
      <Panel flush>
        <FilterBar>
          <Search
            label="Search by member or address"
            value={search}
            onChange={(value) => set({ search: value })}
          />
        </FilterBar>
        <SessionTable
          rows={sessions.data?.items}
          error={sessions.error}
          retry={() => void sessions.refetch()}
          stale={sessions.isPlaceholderData}
          person={{
            header: 'Member',
            cell: (session) => (
              <MemberName
                member={{
                  id: session.userId,
                  displayName: session.userDisplayName,
                  email: session.userEmail,
                }}
              />
            ),
          }}
          onRevoke={
            can('sessions.revoke')
              ? (session) => {
                  revoke.reset()
                  setEnding(session)
                }
              : undefined
          }
          empty={search ? 'No session matches' : 'No active sessions'}
        />
        {sessions.data && (
          <Pagination
            page={page}
            size={SIZE}
            total={sessions.data.total}
            onPage={(next) => set({ page: next })}
          />
        )}
      </Panel>
      {ending && (
        <ConfirmDialog
          title={ending.current ? 'End your own session?' : 'Revoke this session?'}
          action={ending.current ? 'Sign out' : 'Revoke session'}
          danger
          busy={revoke.isPending}
          error={revoke.error ? messageOf(revoke.error) : undefined}
          onConfirm={() => revoke.mutate(ending)}
          onClose={() => setEnding(undefined)}
        >
          <p>
            {ending.userDisplayName} is signed out of {describeDevice(ending)}. Application tokens
            issued through this session are revoked as well.
          </p>
        </ConfirmDialog>
      )}
    </>
  )
}
