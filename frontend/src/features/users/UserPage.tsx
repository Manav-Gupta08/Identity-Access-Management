import { useInfiniteQuery, useQuery, useQueryClient } from '@tanstack/react-query'
import { Ellipsis, KeyRound, Pencil } from 'lucide-react'
import { type ReactNode, useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import { Status, Tag } from '@/components/Badge'
import { Button } from '@/components/Button'
import { ConfirmDialog } from '@/components/Dialog'
import { EventList } from '@/components/EventList'
import { ErrorState, Notice, Spinner } from '@/components/Feedback'
import { Menu, type MenuItem } from '@/components/Menu'
import { Facts, PageHeader, Panel } from '@/components/Panel'
import { SessionTable } from '@/components/SessionTable'
import { Time } from '@/components/Time'
import { useAction } from '@/hooks/useAction'
import { useCan, useSession } from '@/hooks/useSession'
import { humanize, plural } from '@/services/format'
import { http } from '@/services/http'
import { messageOf } from '@/services/problems'
import { queries } from '@/services/queries'
import type { Member, UserSession } from '@/services/types'
import { AssignRolesDialog, EditMemberDialog } from './MemberDialogs'
import { statusTone } from './UsersPage'

const back = { to: '/users', label: 'Users' }

export function UserPage() {
  const { id = '' } = useParams()
  const member = useQuery(queries.member(id))
  if (member.isPending) return <Spinner />
  if (member.isError) {
    return (
      <>
        <PageHeader title="User" back={back} />
        <ErrorState error={member.error} retry={() => void member.refetch()} />
      </>
    )
  }
  return <MemberDetails member={member.data} />
}

interface Operation {
  label: string
  title: string
  text: ReactNode
  action: string
  danger?: boolean
  done: string
  run: () => Promise<unknown>
  leaves?: boolean
}

function MemberDetails({ member }: { member: Member }) {
  const can = useCan()
  const { user } = useSession()
  const navigate = useNavigate()
  const client = useQueryClient()
  const [dialog, setDialog] = useState<'edit' | 'roles'>()
  const [operation, setOperation] = useState<Operation>()
  const self = user.id === member.id
  const url = `/api/v1/users/${member.id}`

  const execute = useAction({
    run: (chosen: Operation) => chosen.run(),
    refresh: [['members', 'list'], ['sessions'], ['dashboard'], ['roles']],
    done: (_, chosen) => chosen.done,
    onDone: (_, chosen) => {
      setOperation(undefined)
      if (chosen.leaves) void navigate('/users')
      else void client.invalidateQueries({ queryKey: ['members', member.id] })
    },
    quiet: true,
  })

  const operations: (Operation | false)[] = [
    member.locked &&
      can('users.update') && {
        label: 'Unlock',
        title: `Unlock ${member.displayName}?`,
        text: 'They can try to sign in again right away instead of waiting for the lockout to end.',
        action: 'Unlock account',
        done: 'Account unlocked',
        run: () => http.post(`${url}/unlock`),
      },
    member.status !== 'DEACTIVATED' &&
      can('users.update') && {
        label: member.status === 'PENDING' ? 'Resend activation link' : 'Send password reset',
        title:
          member.status === 'PENDING' ? 'Resend the activation link?' : 'Send a password reset?',
        text: `${member.email} receives a link to choose a password. The current one keeps working until then.`,
        action: 'Send link',
        done: `Link sent to ${member.email}`,
        run: () => http.post(`${url}/password-reset`),
      },
    member.status === 'ACTIVE' &&
      can('users.update') && {
        label: 'Require password change',
        title: 'Require a new password?',
        text: 'They have to choose a new password before they can do anything else.',
        action: 'Require change',
        done: 'A new password is now required',
        run: () => http.post(`${url}/require-password-change`),
      },
    member.mfaEnabled &&
      !self &&
      can('users.update') && {
        label: 'Reset second factors',
        title: `Reset the second factors of ${member.displayName}?`,
        text: 'Their authenticator app, passkeys and recovery codes stop working and every session ends. Verify who is asking through another channel first.',
        action: 'Reset factors',
        danger: true,
        done: 'Second factors removed',
        run: () => http.delete(`${url}/mfa`),
      },
    (member.status === 'SUSPENDED' || member.status === 'DEACTIVATED') &&
      can('users.disable') && {
        label: 'Reactivate',
        title: `Reactivate ${member.displayName}?`,
        text: 'They can sign in to this organization again with the roles shown here.',
        action: 'Reactivate',
        done: 'Member reactivated',
        run: () => http.post(`${url}/activate`),
      },
    member.status === 'ACTIVE' &&
      !self &&
      can('users.disable') && {
        label: 'Suspend',
        title: `Suspend ${member.displayName}?`,
        text: 'Their sessions and application tokens in this organization end now. Roles are kept, so access can be restored later.',
        action: 'Suspend',
        danger: true,
        done: 'Member suspended',
        run: () => http.post(`${url}/suspend`),
      },
    (member.status === 'ACTIVE' || member.status === 'SUSPENDED') &&
      !self &&
      can('users.disable') && {
        label: 'Deactivate',
        title: `Deactivate ${member.displayName}?`,
        text: 'For people who have left. Their sessions and application tokens in this organization end now, and the record stays for history.',
        action: 'Deactivate',
        danger: true,
        done: 'Member deactivated',
        run: () => http.post(`${url}/deactivate`),
      },
    !self &&
      can('users.disable') && {
        label: 'Remove from organization',
        title: `Remove ${member.displayName}?`,
        text: 'This deletes the membership and its roles. Their account and memberships elsewhere are not affected.',
        action: 'Remove member',
        danger: true,
        done: `${member.displayName} was removed`,
        run: () => http.delete(url),
        leaves: true,
      },
  ]
  const items: MenuItem[] = operations
    .filter((entry) => entry !== false)
    .map((entry) => ({
      label: entry.label,
      ...(entry.danger && { danger: true }),
      onSelect: () => {
        execute.reset()
        setOperation(entry)
      },
    }))

  return (
    <>
      <PageHeader
        title={member.displayName}
        description={
          <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
            {member.email}
            <Status tone={statusTone[member.status]}>{humanize(member.status)}</Status>
          </span>
        }
        back={back}
        actions={
          <>
            {can('roles.assign') && can('roles.read') && (
              <Button icon={KeyRound} onClick={() => setDialog('roles')}>
                Assign roles
              </Button>
            )}
            {can('users.update') && (
              <Button icon={Pencil} onClick={() => setDialog('edit')}>
                Edit
              </Button>
            )}
            {items.length > 0 && (
              <Menu
                items={items}
                trigger={(props) => (
                  <Button icon={Ellipsis} {...props}>
                    More
                  </Button>
                )}
              />
            )}
          </>
        }
      />
      {member.locked && (
        <Notice
          tone="warning"
          className="mb-6"
          title="Temporarily locked"
          text="Too many failed sign-ins. The lock ends by itself, or you can unlock the account now."
        />
      )}
      <div className="grid gap-6">
        <div className="grid items-start gap-6 lg:grid-cols-2">
          <Panel title="Profile">
            <Facts
              items={[
                ['Job title', member.jobTitle],
                ['Department', member.department],
                ['Second factor', member.mfaEnabled ? 'Enabled' : 'Not enabled'],
                ['Last sign-in', <Time key="last" at={member.lastLoginAt} />],
                ['Member since', <Time key="since" at={member.createdAt} />],
                ...Object.entries(member.attributes).map(
                  ([name, value]) => [name, value] as [string, ReactNode],
                ),
              ]}
            />
          </Panel>
          <Panel title="Roles" description={plural(member.roles.length, 'role')}>
            {member.roles.length === 0 ? (
              <p className="text-muted">No roles. This member can only use their own account.</p>
            ) : (
              <ul className="grid gap-2">
                {member.roles.map((role) => (
                  <li key={role.id} className="flex items-center justify-between gap-3">
                    <span className="font-medium">{role.name}</span>
                    <Tag>{role.applicationName ?? 'Organization'}</Tag>
                  </li>
                ))}
              </ul>
            )}
          </Panel>
        </div>
        {can('sessions.read') && <MemberSessions member={member} />}
        {can('audit.read') && <MemberActivity member={member} />}
      </div>
      {dialog === 'edit' && (
        <EditMemberDialog member={member} onClose={() => setDialog(undefined)} />
      )}
      {dialog === 'roles' && (
        <AssignRolesDialog member={member} onClose={() => setDialog(undefined)} />
      )}
      {operation && (
        <ConfirmDialog
          title={operation.title}
          action={operation.action}
          {...(operation.danger && { danger: true })}
          busy={execute.isPending}
          error={execute.error ? messageOf(execute.error) : undefined}
          onConfirm={() => execute.mutate(operation)}
          onClose={() => setOperation(undefined)}
        >
          <p>{operation.text}</p>
        </ConfirmDialog>
      )}
    </>
  )
}

function MemberSessions({ member }: { member: Member }) {
  const can = useCan()
  const sessions = useQuery(queries.memberSessions(member.id))
  const refresh = [['sessions'], ['dashboard']]
  const revoke = useAction({
    run: (session: UserSession) => http.delete(`/api/v1/sessions/${session.id}`),
    refresh,
    done: 'Session revoked',
  })
  const revokeAll = useAction({
    run: () => http.delete<{ revoked: number }>(`/api/v1/users/${member.id}/sessions`),
    refresh,
    done: ({ revoked }) => `${plural(revoked, 'session')} revoked`,
  })
  return (
    <Panel
      title="Sessions"
      flush
      actions={
        can('sessions.revoke') &&
        (sessions.data?.length ?? 0) > 0 && (
          <Button size="sm" busy={revokeAll.isPending} onClick={() => revokeAll.mutate()}>
            Revoke all
          </Button>
        )
      }
    >
      <SessionTable
        rows={sessions.data}
        error={sessions.error}
        retry={() => void sessions.refetch()}
        onRevoke={can('sessions.revoke') ? (session) => revoke.mutate(session) : undefined}
        revoking={revoke.isPending ? revoke.variables.id : undefined}
      />
    </Panel>
  )
}

function MemberActivity({ member }: { member: Member }) {
  const activity = useInfiniteQuery(queries.memberActivity(member.id))
  return (
    <Panel title="Activity" description="Actions by and about this member." flush>
      {activity.isPending ? (
        <Spinner />
      ) : activity.isError ? (
        <ErrorState error={activity.error} retry={() => void activity.refetch()} />
      ) : (
        <EventList
          events={activity.data.pages.flatMap((entry) => entry.items)}
          empty="Nothing recorded yet"
        />
      )}
      {activity.hasNextPage && (
        <div className="border-t border-line p-3 text-center">
          <Button
            size="sm"
            variant="ghost"
            busy={activity.isFetchingNextPage}
            onClick={() => void activity.fetchNextPage()}
          >
            Show older activity
          </Button>
        </div>
      )}
    </Panel>
  )
}
