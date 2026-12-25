import { useQuery } from '@tanstack/react-query'
import { ErrorState, Spinner } from '@/components/Feedback'
import { CheckField } from '@/components/Field'
import { queries } from '@/services/queries'
import type { RoleRef } from '@/services/types'

/**
 * Chooses organization roles. Roles of applications are listed as well once the person holds one,
 * so saving never drops an assignment that is not shown.
 */
export function RolePicker({
  value,
  onChange,
  held = [],
}: {
  value: string[]
  onChange: (value: string[]) => void
  held?: RoleRef[]
}) {
  const roles = useQuery(queries.roles)
  if (roles.isPending) return <Spinner />
  if (roles.isError) return <ErrorState error={roles.error} />
  const known = new Set(roles.data.map((role) => role.id))
  const others = held.filter((role) => !known.has(role.id))
  const toggle = (id: string, on: boolean) =>
    onChange(on ? [...value, id] : value.filter((other) => other !== id))
  return (
    <fieldset className="grid max-h-80 gap-3 overflow-y-auto rounded-md border border-line p-4">
      <legend className="sr-only">Roles</legend>
      {roles.data.map((role) => (
        <CheckField
          key={role.id}
          label={role.name}
          hint={role.description}
          checked={value.includes(role.id)}
          onChange={(event) => toggle(role.id, event.target.checked)}
        />
      ))}
      {others.map((role) => (
        <CheckField
          key={role.id}
          label={role.name}
          hint={`Role in ${role.applicationName ?? 'an application'}`}
          checked={value.includes(role.id)}
          onChange={(event) => toggle(role.id, event.target.checked)}
        />
      ))}
    </fieldset>
  )
}
