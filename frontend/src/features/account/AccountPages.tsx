import { useInfiniteQuery, useQuery, useQueryClient } from '@tanstack/react-query'
import { AppWindow, ExternalLink } from 'lucide-react'
import { useState } from 'react'
import { Tag } from '@/components/Badge'
import { Button } from '@/components/Button'
import { ConfirmDialog } from '@/components/Dialog'
import { EmptyState, ErrorState, Spinner } from '@/components/Feedback'
import { Panel } from '@/components/Panel'
import { SessionTable } from '@/components/SessionTable'
import { SignInTable } from '@/components/SignInTable'
import { useAction } from '@/hooks/useAction'
import { useSession } from '@/hooks/useSession'
import { plural } from '@/services/format'
import { http } from '@/services/http'
import { messageOf } from '@/services/problems'
import { queries } from '@/services/queries'
import { describeScope } from '@/services/scopes'
import { sessionQuery } from '@/services/session'
import type { ConnectedApplication, UserSession } from '@/services/types'
import { AccountHeader } from './AccountHeader'

export { AccountSecurityPage } from './AccountSecurityPage'
export { ProfilePage } from './ProfilePage'

export function AccountSessionsPage() {
  const client = useQueryClient()
  const sessions = useQuery(queries.mySessions)
  const refresh = [['me', 'sessions'], ['sessions'], ['dashboard']]
  const revoke = useAction({
    run: (session: UserSession) => http.delete(`/api/v1/me/sessions/${session.id}`),
    refresh,
    done: 'Signed out of that session',
    onDone: (_, session) => {
      if (session.current) void client.invalidateQueries({ queryKey: sessionQuery.queryKey })
    },
  })
  const others = useAction({
    run: () => http.delete<{ revoked: number }>('/api/v1/me/sessions'),
    refresh,
    done: ({ revoked }) => `Signed out of ${plural(revoked, 'other session')}`,
  })
  const count = sessions.data?.filter((session) => !session.current).length ?? 0
  return (
    <>
      <AccountHeader />
      <Panel
        title="Where you are signed in"
        description="If you do not recognize one, sign it out and change your password."
        flush
        actions={
          count > 0 && (
            <Button size="sm" busy={others.isPending} onClick={() => others.mutate()}>
              Sign out everywhere else
            </Button>
          )
        }
      >
        <SessionTable
          rows={sessions.data}
          error={sessions.error}
          retry={() => void sessions.refetch()}
          onRevoke={(session) => revoke.mutate(session)}
          revoking={revoke.isPending ? revoke.variables.id : undefined}
        />
      </Panel>
    </>
  )
}

export function AccountApplicationsPage() {
  const { organization } = useSession()
  const applications = useQuery(queries.myApplications)
  const [disconnecting, setDisconnecting] = useState<ConnectedApplication>()
  const disconnect = useAction({
    run: (application: ConnectedApplication) =>
      http.delete(`/api/v1/me/applications/${application.id}/consent`),
    refresh: [['me', 'applications']],
    done: (_, application) => `${application.name} is disconnected`,
    onDone: () => setDisconnecting(undefined),
    quiet: true,
  })
  return (
    <>
      <AccountHeader />
      {applications.isPending ? (
        <Spinner />
      ) : applications.isError ? (
        <ErrorState error={applications.error} retry={() => void applications.refetch()} />
      ) : applications.data.length === 0 ? (
        <Panel flush>
          <EmptyState icon={AppWindow} title="No applications yet">
            Applications {organization.name} gives you access to appear here.
          </EmptyState>
        </Panel>
      ) : (
        <Panel title={`Applications in ${organization.name}`} flush>
          <ul className="divide-y divide-line border-t border-line">
            {applications.data.map((application) => (
              <li
                key={application.id}
                className="flex flex-wrap items-center justify-between gap-4 px-5 py-4"
              >
                <div className="min-w-0 flex-1 basis-64">
                  <p className="flex flex-wrap items-center gap-2 font-medium">
                    {application.name}
                    {application.roles.map((role) => (
                      <Tag key={role}>{role}</Tag>
                    ))}
                  </p>
                  {application.description && (
                    <p className="text-muted">{application.description}</p>
                  )}
                  <p className="mt-0.5 text-[13px] text-muted">
                    {!application.accessible
                      ? 'A policy of your organization currently keeps you out.'
                      : application.stepUpNeeded
                        ? 'Asks for a second factor when you open it.'
                        : application.sharedScopes.length > 0
                          ? `Allowed to: ${application.sharedScopes.map(describeScope).join(', ').toLowerCase()}`
                          : null}
                  </p>
                </div>
                <div className="flex gap-2">
                  {application.sharedScopes.length > 0 && (
                    <Button
                      size="sm"
                      onClick={() => {
                        disconnect.reset()
                        setDisconnecting(application)
                      }}
                    >
                      Disconnect
                    </Button>
                  )}
                  {application.launchUrl && application.accessible && (
                    <a
                      href={application.launchUrl}
                      target="_blank"
                      rel="noreferrer"
                      className="inline-flex h-8 items-center gap-2 rounded-md bg-primary-fill px-2.5 text-[13px] font-medium text-white hover:bg-primary-fill-hover"
                    >
                      <ExternalLink className="size-4" aria-hidden />
                      Open
                    </a>
                  )}
                </div>
              </li>
            ))}
          </ul>
        </Panel>
      )}
      {disconnecting && (
        <ConfirmDialog
          title={`Disconnect ${disconnecting.name}?`}
          action="Disconnect"
          danger
          busy={disconnect.isPending}
          error={disconnect.error ? messageOf(disconnect.error) : undefined}
          onConfirm={() => disconnect.mutate(disconnecting)}
          onClose={() => setDisconnecting(undefined)}
        >
          <p>
            It loses access to your data now and has to ask again next time. What it already stored
            is not deleted.
          </p>
        </ConfirmDialog>
      )}
    </>
  )
}

export function AccountActivityPage() {
  const events = useInfiniteQuery(queries.mySignIns)
  return (
    <>
      <AccountHeader />
      <Panel
        title="Sign-in history"
        description="Successful and failed attempts to use your account."
        flush
      >
        <SignInTable
          rows={events.data?.pages.flatMap((page) => page.items)}
          error={events.error}
          retry={() => void events.refetch()}
        />
        {events.hasNextPage && (
          <div className="border-t border-line p-3 text-center">
            <Button
              size="sm"
              variant="ghost"
              busy={events.isFetchingNextPage}
              onClick={() => void events.fetchNextPage()}
            >
              Show older sign-ins
            </Button>
          </div>
        )}
      </Panel>
    </>
  )
}
