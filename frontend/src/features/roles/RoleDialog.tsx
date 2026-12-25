import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { z } from 'zod'
import { Button } from '@/components/Button'
import { Dialog, DialogActions } from '@/components/Dialog'
import { Notice } from '@/components/Feedback'
import { CheckField, SelectField, TextField } from '@/components/Field'
import { useAction } from '@/hooks/useAction'
import { http } from '@/services/http'
import { showProblem } from '@/services/problems'
import type { Permission, Role } from '@/services/types'
import { byCategory } from './RoleManager'

const schema = z.object({
  name: z.string().trim().min(1, 'Enter a name').max(120, 'Use at most 120 characters'),
  key: z
    .string()
    .trim()
    .regex(/^[A-Z][A-Z0-9_]{1,63}$/, 'Use uppercase letters, digits and underscores'),
  description: z.string().trim().max(500, 'Use at most 500 characters'),
  parentRoleId: z.string(),
})
type Input = z.infer<typeof schema>

/** Suggests a key from a name: "Billing admin" becomes BILLING_ADMIN. */
export const keyFrom = (name: string) =>
  name
    .normalize('NFKD')
    .replaceAll(/\p{Mark}/gu, '')
    .toUpperCase()
    .replaceAll(/[^A-Z0-9]+/g, '_')
    .replaceAll(/^[_0-9]+|_+$/g, '')
    .slice(0, 64)

export function RoleDialog({
  role,
  applicationId,
  roles,
  permissions,
  onClose,
  onSaved,
}: {
  role?: Role
  applicationId?: string
  roles: Role[]
  permissions: Permission[]
  onClose: () => void
  onSaved: (role: Role) => void
}) {
  const [granted, setGranted] = useState(new Set(role?.permissions))
  const form = useForm<Input>({
    resolver: zodResolver(schema),
    defaultValues: {
      name: role?.name ?? '',
      key: role?.key ?? '',
      description: role?.description ?? '',
      parentRoleId: role?.parentRoleId ?? '',
    },
  })
  const { errors, dirtyFields } = form.formState
  const parentRoleId = useWatch({ control: form.control, name: 'parentRoleId' })
  const parent = roles.find((entry) => entry.id === parentRoleId)
  const inherited = new Set(parent && [...parent.permissions, ...parent.inheritedPermissions])

  const save = useAction({
    run: ({ key, ...input }: Input) => {
      const body = {
        ...input,
        description: input.description || undefined,
        parentRoleId: input.parentRoleId || undefined,
        permissions: [...granted].filter((permission) => !inherited.has(permission)),
      }
      return role
        ? http.put<Role>(`/api/v1/roles/${role.id}`, { ...body, version: role.version })
        : http.post<Role>('/api/v1/roles', { ...body, key, applicationId })
    },
    refresh: [['roles'], ['members']],
    done: role ? 'Role saved' : 'Role created',
    onDone: (saved) => {
      onClose()
      onSaved(saved)
    },
    quiet: true,
  })

  return (
    <Dialog
      title={role ? `Edit ${role.name}` : 'Create role'}
      description="You can only include permissions you hold yourself."
      onClose={onClose}
      wide
    >
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) =>
          save.mutate(input, { onError: (error) => showProblem(error, form) }),
        )}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField
            label="Name"
            autoComplete="off"
            error={errors.name?.message}
            {...form.register('name', {
              onChange: (event) => {
                if (!role && !dirtyFields.key) form.setValue('key', keyFrom(event.target.value))
              },
            })}
          />
          <TextField
            label="Key"
            hint={role ? 'Applications rely on it, so it cannot change.' : 'Sent to applications.'}
            autoComplete="off"
            readOnly={Boolean(role)}
            error={errors.key?.message}
            {...form.register('key')}
          />
          <TextField
            label="Description (optional)"
            autoComplete="off"
            error={errors.description?.message}
            {...form.register('description')}
          />
          <SelectField
            label="Includes everything in (optional)"
            error={errors.parentRoleId?.message}
            {...form.register('parentRoleId')}
          >
            <option value="">No other role</option>
            {roles
              // Ownership cannot be inherited, and a role cannot include itself.
              .filter((entry) => entry.id !== role?.id && !(entry.builtIn && entry.key === 'OWNER'))
              .map((entry) => (
                <option key={entry.id} value={entry.id}>
                  {entry.name}
                </option>
              ))}
          </SelectField>
        </div>
        <fieldset>
          <legend className="mb-2 text-[13px] font-medium">Permissions</legend>
          {permissions.length === 0 ? (
            <p className="text-muted">Define permissions for this application first.</p>
          ) : (
            <div className="grid max-h-80 gap-5 overflow-y-auto rounded-md border border-line p-4 sm:grid-cols-2">
              {byCategory(permissions).map(([category, items]) => (
                <div key={category} className="grid content-start gap-2">
                  <p className="text-xs font-medium text-muted">{category}</p>
                  {items.map((permission) => (
                    <CheckField
                      key={permission.key}
                      label={<span className="font-normal">{permission.description}</span>}
                      hint={inherited.has(permission.key) ? `From ${parent?.name}` : undefined}
                      disabled={inherited.has(permission.key)}
                      checked={inherited.has(permission.key) || granted.has(permission.key)}
                      onChange={(event) => {
                        const next = new Set(granted)
                        if (event.target.checked) next.add(permission.key)
                        else next.delete(permission.key)
                        setGranted(next)
                      }}
                    />
                  ))}
                </div>
              ))}
            </div>
          )}
        </fieldset>
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="primary" busy={save.isPending}>
            {role ? 'Save role' : 'Create role'}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  )
}
