import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { useNavigate } from 'react-router'
import { z } from 'zod'
import { Button } from '@/components/Button'
import { Dialog, DialogActions } from '@/components/Dialog'
import { Notice } from '@/components/Feedback'
import { TextField } from '@/components/Field'
import { useAction } from '@/hooks/useAction'
import { useCan } from '@/hooks/useSession'
import { http } from '@/services/http'
import { messageOf, showProblem } from '@/services/problems'
import type { Invitation, Member } from '@/services/types'
import { RolePicker } from './RolePicker'

const optional = (limit: number) => z.string().trim().max(limit, `Use at most ${limit} characters`)

const memberSchema = z.object({
  displayName: z.string().trim().min(1, 'Enter a name').max(120, 'Use at most 120 characters'),
  email: z.email('Enter a valid email address'),
  jobTitle: optional(120),
  department: optional(120),
})
type MemberInput = z.infer<typeof memberSchema>

/** Creates an account directly. The person chooses their own password through an emailed link. */
export function CreateMemberDialog({ onClose }: { onClose: () => void }) {
  const can = useCan()
  const navigate = useNavigate()
  const [roleIds, setRoleIds] = useState<string[]>([])
  const form = useForm<MemberInput>({
    resolver: zodResolver(memberSchema),
    defaultValues: { displayName: '', email: '', jobTitle: '', department: '' },
  })
  const { errors } = form.formState
  const create = useAction({
    run: (input: MemberInput) =>
      http.post<Member>('/api/v1/users', {
        ...input,
        jobTitle: input.jobTitle || undefined,
        department: input.department || undefined,
        attributes: {},
        roleIds,
      }),
    refresh: [['members'], ['dashboard']],
    done: (member) => `Sent ${member.displayName} a link to activate the account`,
    onDone: (member) => {
      onClose()
      void navigate(`/users/${member.id}`)
    },
    quiet: true,
  })
  return (
    <Dialog
      title="Create user"
      description="They receive a link to choose a password and activate the account."
      onClose={onClose}
    >
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) =>
          create.mutate(input, { onError: (error) => showProblem(error, form) }),
        )}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <TextField
          label="Name"
          autoComplete="off"
          error={errors.displayName?.message}
          {...form.register('displayName')}
        />
        <TextField
          label="Email"
          type="email"
          autoComplete="off"
          error={errors.email?.message}
          {...form.register('email')}
        />
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField
            label="Job title (optional)"
            error={errors.jobTitle?.message}
            {...form.register('jobTitle')}
          />
          <TextField
            label="Department (optional)"
            error={errors.department?.message}
            {...form.register('department')}
          />
        </div>
        {can('roles.read') && can('roles.assign') && (
          <div className="grid gap-1.5">
            <p className="text-[13px] font-medium">Roles</p>
            <RolePicker value={roleIds} onChange={setRoleIds} />
          </div>
        )}
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="primary" busy={create.isPending}>
            Create user
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  )
}

const inviteSchema = z.object({ email: z.email('Enter a valid email address') })

export function InviteDialog({ onClose }: { onClose: () => void }) {
  const can = useCan()
  const [roleIds, setRoleIds] = useState<string[]>([])
  const form = useForm({ resolver: zodResolver(inviteSchema), defaultValues: { email: '' } })
  const { errors } = form.formState
  const invite = useAction({
    run: (input: { email: string }) =>
      http.post<Invitation>('/api/v1/invitations', { ...input, roleIds }),
    refresh: [['invitations'], ['dashboard']],
    done: (_, { email }) => `Invitation sent to ${email}`,
    onDone: onClose,
    quiet: true,
  })
  return (
    <Dialog
      title="Invite someone"
      description="They join after accepting the link we email them, with an existing or a new account."
      onClose={onClose}
    >
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) =>
          invite.mutate(input, { onError: (error) => showProblem(error, form) }),
        )}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <TextField
          label="Email"
          type="email"
          autoComplete="off"
          error={errors.email?.message}
          {...form.register('email')}
        />
        {can('roles.read') && can('roles.assign') && (
          <div className="grid gap-1.5">
            <p className="text-[13px] font-medium">Roles</p>
            <RolePicker value={roleIds} onChange={setRoleIds} />
          </div>
        )}
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="primary" busy={invite.isPending}>
            Send invitation
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  )
}

export function AssignRolesDialog({ member, onClose }: { member: Member; onClose: () => void }) {
  const [roleIds, setRoleIds] = useState(member.roles.map((role) => role.id))
  const save = useAction({
    run: () => http.put<Member>(`/api/v1/users/${member.id}/roles`, { roleIds }),
    refresh: [['members'], ['roles'], ['sessions']],
    done: `Roles of ${member.displayName} updated`,
    onDone: onClose,
    quiet: true,
  })
  return (
    <Dialog
      title={`Roles of ${member.displayName}`}
      description="Changes apply to the next request they make. You can only grant permissions you hold yourself."
      onClose={onClose}
    >
      {save.error && <Notice tone="danger" className="mb-4" text={messageOf(save.error)} />}
      <RolePicker value={roleIds} onChange={setRoleIds} held={member.roles} />
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="primary" busy={save.isPending} onClick={() => save.mutate()}>
          Save roles
        </Button>
      </DialogActions>
    </Dialog>
  )
}

const detailsSchema = z.object({
  jobTitle: optional(120),
  department: optional(120),
  attributes: z.array(
    z.object({
      name: z
        .string()
        .trim()
        .regex(/^[a-z][a-z0-9_]{0,39}$/, 'Use lowercase letters, digits and underscores'),
      value: z.string().trim().min(1, 'Enter a value').max(200, 'Use at most 200 characters'),
    }),
  ),
})
type Details = z.infer<typeof detailsSchema>

export function EditMemberDialog({ member, onClose }: { member: Member; onClose: () => void }) {
  const form = useForm<Details>({
    resolver: zodResolver(detailsSchema),
    defaultValues: {
      jobTitle: member.jobTitle ?? '',
      department: member.department ?? '',
      attributes: Object.entries(member.attributes).map(([name, value]) => ({ name, value })),
    },
  })
  const { errors } = form.formState
  const attributes = useWatch({ control: form.control, name: 'attributes' })
  const save = useAction({
    run: (input: Details) =>
      http.put<Member>(`/api/v1/users/${member.id}`, {
        jobTitle: input.jobTitle || undefined,
        department: input.department || undefined,
        attributes: Object.fromEntries(input.attributes.map(({ name, value }) => [name, value])),
      }),
    refresh: [['members']],
    done: 'Details saved',
    onDone: onClose,
    quiet: true,
  })
  return (
    <Dialog
      title={`Edit ${member.displayName}`}
      description="These details belong to this organization. Access policies can use them."
      onClose={onClose}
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
            label="Job title"
            error={errors.jobTitle?.message}
            {...form.register('jobTitle')}
          />
          <TextField
            label="Department"
            error={errors.department?.message}
            {...form.register('department')}
          />
        </div>
        <fieldset className="grid gap-3">
          <legend className="mb-1.5 text-[13px] font-medium">Attributes</legend>
          {attributes.map((_, index) => (
            // Rows have no identity of their own; they are only added at the end or removed.
            // oxlint-disable-next-line react/no-array-index-key
            <div key={index} className="grid grid-cols-[1fr_1fr_auto] items-end gap-2">
              <TextField
                label="Name"
                autoComplete="off"
                error={errors.attributes?.[index]?.name?.message}
                {...form.register(`attributes.${index}.name`)}
              />
              <TextField
                label="Value"
                autoComplete="off"
                error={errors.attributes?.[index]?.value?.message}
                {...form.register(`attributes.${index}.value`)}
              />
              <Button
                variant="ghost"
                onClick={() =>
                  form.setValue(
                    'attributes',
                    attributes.filter((__, other) => other !== index),
                  )
                }
              >
                Remove
              </Button>
            </div>
          ))}
          <Button
            size="sm"
            className="justify-self-start"
            onClick={() => form.setValue('attributes', [...attributes, { name: '', value: '' }])}
          >
            Add attribute
          </Button>
        </fieldset>
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="primary" busy={save.isPending}>
            Save details
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  )
}
