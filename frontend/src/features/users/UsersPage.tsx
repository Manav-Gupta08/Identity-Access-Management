import { useQuery } from '@tanstack/react-query'
import { MailPlus, UserPlus, Users } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { Avatar, Status, Tag, type Tone } from '@/components/Badge'
import { Button, ButtonLink } from '@/components/Button'
import { ConfirmDialog } from '@/components/Dialog'
import { EmptyState } from '@/components/Feedback'
import { FilterBar, FilterSelect } from '@/components/FilterBar'
import { PageHeader, Panel } from '@/components/Panel'
import { Search } from '@/components/Search'
import { Pagination, Table } from '@/components/Table'
import { Tabs } from '@/components/Tabs'
import { Time } from '@/components/Time'
import { useAction } from '@/hooks/useAction'
import { useFilters } from '@/hooks/useFilters'
import { useCan } from '@/hooks/useSession'
import { humanize } from '@/services/format'
import { http } from '@/services/http'
import { messageOf } from '@/services/problems'
import { queries } from '@/services/queries'
import type { Invitation, Member, MemberStatus } from '@/services/types'
import { CreateMemberDialog, InviteDialog } from './MemberDialogs'

const SIZE = 25

export const statusTone: Record<MemberStatus, Tone> = {
  ACTIVE: 'success',
  PENDING: 'warning',
  SUSPENDED: 'danger',
  DEACTIVATED: 'neutral',
}

const tabs = (
  <Tabs
    label="Users"
    items={[
      { to: '/users', label: 'Members' },
      { to: '/users/invitations', label: 'Invitations' },
    ]}
  />
)

export function MemberName({ member }: { member: Pick<Member, 'id' | 'displayName' | 'email'> }) {
  return (
    <span className="flex max-w-44 min-w-0 items-center gap-3 sm:max-w-none">
      <Avatar name={member.displayName} />
      <span className="min-w-0">
        <Link
          to={`/users/${member.id}`}
          className="block truncate font-medium underline-offset-4 hover:underline"
        >
          {member.displayName}
        </Link>
        <span className="block truncate text-[13px] text-muted">{member.email}</span>
      </span>
    </span>
  )
}

export function UsersPage() {
  const can = useCan()
  const { get, set, page } = useFilters()
  const [creating, setCreating] = useState(false)
  const filters = {
    search: get('search'),
    status: get('status'),
    roleId: get('role'),
    mfa: get('mfa'),
  }
  const sort = get('sort') || 'name'
  const members = useQuery(queries.members({ ...filters, sort, page, size: SIZE }))
  const roles = useQuery({ ...queries.roles, enabled: can('roles.read') })
  const filtered = Object.values(filters).some(Boolean)
  return (
    <>
      <PageHeader
        title="Users"
        description="Everyone who belongs to this organization."
        actions={
          <>
            {can('users.create') && (
              <Button icon={UserPlus} onClick={() => setCreating(true)}>
                Create user
              </Button>
            )}
            {can('users.invite') && (
              <ButtonLink to="/users/invitations?new" icon={MailPlus} variant="primary">
                Invite people
              </ButtonLink>
            )}
          </>
        }
      />
      {tabs}
      <Panel flush>
        <FilterBar>
          <Search
            label="Search by name or email"
            value={filters.search}
            onChange={(search) => set({ search })}
          />
          <FilterSelect
            label="Status"
            all="Any status"
            value={filters.status}
            onChange={(status) => set({ status })}
            options={Object.keys(statusTone).map((status) => [status, humanize(status)])}
          />
          {roles.data && (
            <FilterSelect
              label="Role"
              all="Any role"
              value={filters.roleId}
              onChange={(role) => set({ role })}
              options={roles.data.map((role) => [role.id, role.name])}
            />
          )}
          <FilterSelect
            label="Second factor"
            all="With or without MFA"
            value={filters.mfa}
            onChange={(mfa) => set({ mfa })}
            options={[
              ['true', 'With MFA'],
              ['false', 'Without MFA'],
            ]}
          />
          <FilterSelect
            label="Sort by"
            value={sort}
            onChange={(value) => set({ sort: value })}
            options={[
              ['name', 'By name'],
              ['-created', 'Newest first'],
              ['-lastLogin', 'Recently signed in'],
            ]}
          />
        </FilterBar>
        <Table
          label="Members"
          rows={members.data?.items}
          rowKey={(member) => member.id}
          error={members.error}
          retry={() => void members.refetch()}
          stale={members.isPlaceholderData}
          columns={[
            { header: 'Name', cell: (member) => <MemberName member={member} /> },
            {
              header: 'Status',
              cell: (member) => (
                <span className="flex flex-wrap items-center gap-2">
                  <Status tone={statusTone[member.status]}>{humanize(member.status)}</Status>
                  {member.locked && <Tag>Locked</Tag>}
                </span>
              ),
            },
            {
              header: 'Roles',
              className: 'hidden md:table-cell',
              cell: (member) => (
                <span className="flex flex-wrap gap-1">
                  {member.roles.slice(0, 3).map((role) => (
                    <Tag key={role.id}>{role.name}</Tag>
                  ))}
                  {member.roles.length > 3 && <Tag>+{member.roles.length - 3}</Tag>}
                </span>
              ),
            },
            {
              header: 'MFA',
              className: 'hidden sm:table-cell',
              cell: (member) =>
                member.mfaEnabled ? 'On' : <span className="text-muted">Off</span>,
            },
            {
              header: 'Last sign-in',
              className: 'hidden lg:table-cell',
              cell: (member) => <Time at={member.lastLoginAt} />,
            },
          ]}
          empty={
            <EmptyState icon={Users} title={filtered ? 'No one matches' : 'No members yet'}>
              {filtered ? 'Try another search or clear a filter.' : 'Invite people to get started.'}
            </EmptyState>
          }
        />
        {members.data && (
          <Pagination
            page={page}
            size={SIZE}
            total={members.data.total}
            onPage={(next) => set({ page: next })}
          />
        )}
      </Panel>
      {creating && <CreateMemberDialog onClose={() => setCreating(false)} />}
    </>
  )
}

export function InvitationsPage() {
  const can = useCan()
  const { has, set } = useFilters()
  const invitations = useQuery(queries.invitations)
  const [revoking, setRevoking] = useState<Invitation>()
  const refresh = [['invitations'], ['dashboard']]
  const resend = useAction({
    run: (invitation: Invitation) => http.post(`/api/v1/invitations/${invitation.id}/resend`),
    refresh,
    done: (_, invitation) => `Sent a new invitation to ${invitation.email}`,
  })
  const revoke = useAction({
    run: (invitation: Invitation) => http.delete(`/api/v1/invitations/${invitation.id}`),
    refresh,
    done: 'Invitation withdrawn',
    onDone: () => setRevoking(undefined),
    quiet: true,
  })
  return (
    <>
      <PageHeader
        title="Users"
        description="Everyone who belongs to this organization."
        actions={
          can('users.invite') && (
            <Button icon={MailPlus} variant="primary" onClick={() => set({ new: '1' })}>
              Invite people
            </Button>
          )
        }
      />
      {tabs}
      <Panel flush>
        <Table
          label="Invitations"
          rows={invitations.data}
          rowKey={(invitation) => invitation.id}
          error={invitations.error}
          retry={() => void invitations.refetch()}
          columns={[
            {
              header: 'Email',
              cell: (invitation) => <span className="font-medium">{invitation.email}</span>,
            },
            {
              header: 'Status',
              cell: (invitation) => (
                <Status tone={invitation.status === 'PENDING' ? 'warning' : 'neutral'}>
                  {humanize(invitation.status)}
                </Status>
              ),
            },
            {
              header: 'Roles',
              className: 'hidden md:table-cell',
              cell: (invitation) => (
                <span className="flex flex-wrap gap-1">
                  {invitation.roles.map((role) => (
                    <Tag key={role}>{role}</Tag>
                  ))}
                </span>
              ),
            },
            {
              header: 'Invited by',
              className: 'hidden lg:table-cell',
              cell: (invitation) => invitation.invitedBy ?? 'System',
            },
            {
              header: 'Expires',
              className: 'hidden sm:table-cell',
              cell: (invitation) => <Time at={invitation.expiresAt} />,
            },
            {
              header: 'Actions',
              quiet: true,
              cell: (invitation) =>
                can('users.invite') && (
                  <span className="flex justify-end gap-1">
                    <Button
                      size="sm"
                      variant="ghost"
                      busy={resend.isPending && resend.variables.id === invitation.id}
                      onClick={() => resend.mutate(invitation)}
                    >
                      Resend
                    </Button>
                    <Button size="sm" variant="ghost" onClick={() => setRevoking(invitation)}>
                      Withdraw
                    </Button>
                  </span>
                ),
            },
          ]}
          empty={
            <EmptyState icon={MailPlus} title="No open invitations">
              People you invite appear here until they accept.
            </EmptyState>
          }
        />
      </Panel>
      {has('new') && can('users.invite') && (
        <InviteDialog onClose={() => set({ new: undefined })} />
      )}
      {revoking && (
        <ConfirmDialog
          title="Withdraw this invitation?"
          action="Withdraw invitation"
          danger
          busy={revoke.isPending}
          error={revoke.error ? messageOf(revoke.error) : undefined}
          onConfirm={() => revoke.mutate(revoking)}
          onClose={() => setRevoking(undefined)}
        >
          <p>The link sent to {revoking.email} stops working immediately.</p>
        </ConfirmDialog>
      )}
    </>
  )
}
