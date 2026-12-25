import { useQuery } from '@tanstack/react-query'
import { clsx } from 'clsx'
import { Check, KeyRound, Plus } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { Status, Tag } from '@/components/Badge'
import { Button } from '@/components/Button'
import { ConfirmDialog } from '@/components/Dialog'
import { EmptyState, ErrorState, Spinner } from '@/components/Feedback'
import { Panel } from '@/components/Panel'
import { useAction } from '@/hooks/useAction'
import { useCan } from '@/hooks/useSession'
import { humanize, plural } from '@/services/format'
import { http } from '@/services/http'
import { messageOf } from '@/services/problems'
import { queries } from '@/services/queries'
import type { Permission, Role } from '@/services/types'
import { RoleDialog } from './RoleDialog'

/** Groups permissions by the area they belong to, keeping the order the server sent. */
export function byCategory(permissions: Permission[]): [string, Permission[]][] {
  const groups = new Map<string, Permission[]>()
  for (const permission of permissions) {
    groups.set(permission.category, [...(groups.get(permission.category) ?? []), permission])
  }
  return [...groups]
}

/** Lists the roles of the organization, or of one application, beside the details of one role. */
export function RoleManager({
  applicationId,
  selected,
  onSelect,
}: {
  applicationId?: string
  selected?: string
  onSelect?: (id: string | undefined) => void
}) {
  const can = useCan()
  const roles = useQuery(applicationId ? queries.applicationRoles(applicationId) : queries.roles)
  const permissions = useQuery(queries.permissions(applicationId))
  const [local, setLocal] = useState<string>()
  const [editing, setEditing] = useState<Role | 'new'>()
  const select = onSelect ?? setLocal

  const error = roles.error ?? permissions.error
  if (error) return <ErrorState error={error} retry={() => void roles.refetch()} />
  if (!roles.data || !permissions.data) return <Spinner />

  const manage = can('roles.manage')
  const role = roles.data.find((entry) => entry.id === (selected ?? local)) ?? roles.data[0]
  const dialog = editing && (
    <RoleDialog
      {...(editing !== 'new' && { role: editing })}
      {...(applicationId && { applicationId })}
      roles={roles.data}
      permissions={permissions.data}
      onClose={() => setEditing(undefined)}
      onSaved={(saved) => select(saved.id)}
    />
  )

  if (!role) {
    return (
      <Panel flush>
        <EmptyState
          icon={KeyRound}
          title="No roles yet"
          action={
            manage && (
              <Button variant="primary" icon={Plus} onClick={() => setEditing('new')}>
                Create role
              </Button>
            )
          }
        >
          {applicationId
            ? 'Roles group the permissions of this application and are sent to it when a member signs in.'
            : 'Roles group permissions, so they can be assigned together.'}
        </EmptyState>
        {dialog}
      </Panel>
    )
  }
  return (
    <div className="grid items-start gap-6 lg:grid-cols-[18rem_minmax(0,1fr)]">
      <Panel
        title="Roles"
        flush
        actions={
          manage && (
            <Button size="sm" icon={Plus} onClick={() => setEditing('new')}>
              Create role
            </Button>
          )
        }
      >
        <ul className="grid gap-0.5 p-2 pt-0">
          {roles.data.map((entry) => (
            <li key={entry.id}>
              <button
                type="button"
                aria-current={entry.id === role.id ? 'true' : undefined}
                className={clsx(
                  'flex w-full items-center justify-between gap-3 rounded-md px-3 py-2 text-left transition-colors',
                  entry.id === role.id ? 'bg-hover' : 'hover:bg-elevated',
                )}
                onClick={() => select(entry.id)}
              >
                <span className="min-w-0">
                  <span className="block truncate font-medium">{entry.name}</span>
                  <span className="block text-[13px] text-muted">
                    {plural(entry.memberCount, 'member')}
                  </span>
                </span>
                {entry.builtIn && <Tag>Built in</Tag>}
              </button>
            </li>
          ))}
        </ul>
      </Panel>
      <RoleDetails
        key={role.id}
        role={role}
        permissions={permissions.data}
        manage={manage && !role.builtIn}
        onEdit={() => setEditing(role)}
        onDeleted={() => select(undefined)}
      />
      {dialog}
    </div>
  )
}

function RoleDetails({
  role,
  permissions,
  manage,
  onEdit,
  onDeleted,
}: {
  role: Role
  permissions: Permission[]
  manage: boolean
  onEdit: () => void
  onDeleted: () => void
}) {
  const [deleting, setDeleting] = useState(false)
  const remove = useAction({
    run: () => http.delete(`/api/v1/roles/${role.id}`),
    refresh: [['roles'], ['members']],
    done: `${role.name} deleted`,
    onDone: onDeleted,
    quiet: true,
  })
  const direct = new Set(role.permissions)
  const inherited = new Set(role.inheritedPermissions)
  return (
    <div className="grid gap-6">
      <Panel
        title={role.name}
        description={
          <>
            {role.description && <span className="block">{role.description}</span>}
            <code className="font-mono text-xs">{role.key}</code>
            {role.parentRoleName && <> · includes everything in {role.parentRoleName}</>}
          </>
        }
        actions={
          manage && (
            <>
              <Button size="sm" onClick={onEdit}>
                Edit
              </Button>
              <Button size="sm" onClick={() => setDeleting(true)}>
                Delete
              </Button>
            </>
          )
        }
      >
        {permissions.length === 0 ? (
          <p className="text-muted">This application has no permissions yet.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left" aria-label={`Permissions of ${role.name}`}>
              <thead className="sr-only">
                <tr>
                  <th scope="col">Permission</th>
                  <th scope="col">Granted</th>
                </tr>
              </thead>
              {byCategory(permissions).map(([category, items]) => (
                <tbody key={category}>
                  <tr>
                    <th
                      colSpan={2}
                      scope="colgroup"
                      className="pt-4 pb-1.5 text-xs font-medium text-muted"
                    >
                      {category}
                    </th>
                  </tr>
                  {items.map((permission) => {
                    const granted = direct.has(permission.key) || inherited.has(permission.key)
                    return (
                      <tr key={permission.key} className="border-t border-line">
                        <td className={clsx('py-2 pr-4', !granted && 'text-muted')}>
                          {permission.description}
                          <code className="ml-2 hidden font-mono text-xs text-muted sm:inline">
                            {permission.key}
                          </code>
                        </td>
                        <td className="w-28 py-2 text-right text-[13px]">
                          {granted ? (
                            <span className="inline-flex items-center gap-1.5">
                              <Check className="size-4 text-success" aria-hidden />
                              {direct.has(permission.key) ? 'Granted' : 'Inherited'}
                            </span>
                          ) : (
                            <span className="text-muted">No</span>
                          )}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              ))}
            </table>
          </div>
        )}
      </Panel>
      <RoleMembers role={role} />
      {deleting && (
        <ConfirmDialog
          title={`Delete ${role.name}?`}
          action="Delete role"
          danger
          busy={remove.isPending}
          error={remove.error ? messageOf(remove.error) : undefined}
          onConfirm={() => remove.mutate()}
          onClose={() => setDeleting(false)}
        >
          <p>
            {role.memberCount === 0
              ? 'Nobody holds this role.'
              : `${plural(role.memberCount, 'member')} will lose the access it grants.`}
          </p>
        </ConfirmDialog>
      )}
    </div>
  )
}

function RoleMembers({ role }: { role: Role }) {
  const can = useCan()
  const members = useQuery(queries.roleMembers(role.id))
  return (
    <Panel title="Members" description={plural(role.memberCount, 'member')}>
      {members.isPending ? (
        <Spinner />
      ) : members.isError ? (
        <ErrorState error={members.error} retry={() => void members.refetch()} />
      ) : members.data.length === 0 ? (
        <p className="text-muted">Nobody holds this role. Assign it from a member&apos;s page.</p>
      ) : (
        <ul className="divide-y divide-line">
          {members.data.map((member) => (
            <li key={member.userId} className="flex items-center justify-between gap-4 py-2.5">
              <span className="min-w-0">
                {can('users.read') ? (
                  <Link
                    to={`/users/${member.userId}`}
                    className="block truncate font-medium underline-offset-4 hover:underline"
                  >
                    {member.displayName}
                  </Link>
                ) : (
                  <span className="block truncate font-medium">{member.displayName}</span>
                )}
                <span className="block truncate text-[13px] text-muted">{member.email}</span>
              </span>
              {member.status !== 'ACTIVE' && (
                <Status tone="neutral">{humanize(member.status)}</Status>
              )}
            </li>
          ))}
        </ul>
      )}
    </Panel>
  )
}
