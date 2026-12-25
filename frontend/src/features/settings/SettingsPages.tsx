import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { Controller, type FieldPath, useForm } from 'react-hook-form'
import { z } from 'zod'
import { Button } from '@/components/Button'
import { Copyable } from '@/components/Copy'
import { ErrorState, Notice, Spinner } from '@/components/Feedback'
import { CheckField, SelectField, TextField } from '@/components/Field'
import { ListInput } from '@/components/ListInput'
import { Facts, PageHeader, Panel } from '@/components/Panel'
import { Tabs } from '@/components/Tabs'
import { Time } from '@/components/Time'
import { useAction } from '@/hooks/useAction'
import { useCan } from '@/hooks/useSession'
import { count } from '@/services/format'
import { http } from '@/services/http'
import { showProblem } from '@/services/problems'
import { queries } from '@/services/queries'
import { sessionQuery } from '@/services/session'
import type { OrganizationDetails, SecurityPolicy } from '@/services/types'

function Header() {
  const can = useCan()
  return (
    <>
      <PageHeader title="Settings" description="How this organization works and protects itself." />
      <Tabs
        label="Settings"
        items={[
          { to: '/settings', label: 'General' },
          ...(can('policies.read') ? [{ to: '/settings/security', label: 'Security policy' }] : []),
        ]}
      />
    </>
  )
}

export function OrganizationSettingsPage() {
  const organization = useQuery(queries.organization)
  return (
    <>
      <Header />
      {organization.isError ? (
        <ErrorState error={organization.error} retry={() => void organization.refetch()} />
      ) : organization.data ? (
        <General key={organization.data.name} organization={organization.data} />
      ) : (
        <Spinner />
      )}
    </>
  )
}

const nameSchema = z.object({
  name: z.string().trim().min(1, 'Enter a name').max(120, 'Use at most 120 characters'),
})

function General({ organization }: { organization: OrganizationDetails }) {
  const can = useCan()
  const client = useQueryClient()
  const form = useForm({
    resolver: zodResolver(nameSchema),
    defaultValues: { name: organization.name },
  })
  const { errors, isDirty } = form.formState
  const save = useAction({
    run: (input: { name: string }) =>
      http.patch<OrganizationDetails>('/api/v1/organization', input),
    refresh: [['organization']],
    done: 'Name saved',
    onDone: () => void client.invalidateQueries({ queryKey: sessionQuery.queryKey }),
    quiet: true,
  })
  const loginUrl = `${window.location.origin}/login?organization=${organization.slug}`
  return (
    <div className="grid gap-6">
      {can('organization.update') && (
        <Panel title="Name">
          <form
            noValidate
            className="grid max-w-lg gap-4"
            onSubmit={form.handleSubmit((input) =>
              save.mutate(input, { onError: (error) => showProblem(error, form) }),
            )}
          >
            {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
            <TextField
              label="Organization name"
              hint="Shown to members when they sign in and in emails."
              error={errors.name?.message}
              {...form.register('name')}
            />
            <Button
              type="submit"
              variant="primary"
              className="justify-self-start"
              busy={save.isPending}
              disabled={!isDirty}
            >
              Save name
            </Button>
          </form>
        </Panel>
      )}
      <Panel title="Details">
        <Facts
          items={[
            ['Name', organization.name],
            ['Identifier', <Copyable key="slug" value={organization.slug} label="identifier" />],
            ['Sign-in link', <Copyable key="login" value={loginUrl} label="sign-in link" />],
            ['Members', count(organization.memberCount)],
            ['Applications', count(organization.applicationCount)],
            ['Created', <Time key="created" at={organization.createdAt} />],
          ]}
        />
      </Panel>
    </div>
  )
}

export function SecurityPolicyPage() {
  const policy = useQuery(queries.securityPolicy)
  return (
    <>
      <Header />
      {policy.isError ? (
        <ErrorState error={policy.error} retry={() => void policy.refetch()} />
      ) : policy.data ? (
        <PolicyForm key={policy.data.version} policy={policy.data} />
      ) : (
        <Spinner />
      )}
    </>
  )
}

const whole = (low: number, high: number) =>
  z
    .number({ error: 'Enter a number' })
    .int('Enter a whole number')
    .min(low, `At least ${low}`)
    .max(high, `At most ${high.toLocaleString()}`)

const optionalDays = (low: number, high: number) =>
  z
    .string()
    .trim()
    .refine(
      (value) => value === '' || (/^\d+$/.test(value) && +value >= low && +value <= high),
      `Leave empty or enter ${low} to ${high} days`,
    )

const policySchema = z.object({
  passwordMinLength: whole(8, 64),
  passwordHistoryCount: whole(0, 24),
  passwordMaxAgeDays: optionalDays(30, 730),
  passwordBlocklist: z.array(z.string()),
  mfaRequirement: z.enum(['OPTIONAL', 'ADMINISTRATORS', 'EVERYONE']),
  allowPassword: z.boolean(),
  allowPasskey: z.boolean(),
  sessionLifetimeMinutes: whole(15, 43_200),
  idleTimeoutMinutes: whole(5, 43_200),
  maxFailedLogins: whole(3, 20),
  lockoutMinutes: whole(1, 1_440),
  stepUpWindowMinutes: whole(1, 60),
  allowedScopes: z.array(z.string()).min(1, 'Keep at least one scope'),
  selfRegistrationEnabled: z.boolean(),
  allowedEmailDomains: z.array(z.string()),
  invitationExpiryHours: whole(1, 720),
  inactiveUserSuspendDays: optionalDays(14, 730),
  auditRetentionDays: whole(30, 3_650),
})
type PolicyInput = z.infer<typeof policySchema>

function Section({
  title,
  description,
  children,
}: {
  title: string
  description: string
  children: ReactNode
}) {
  return (
    <Panel title={title} description={description}>
      <div className="grid gap-5 sm:grid-cols-2">{children}</div>
    </Panel>
  )
}

function PolicyForm({ policy }: { policy: SecurityPolicy }) {
  const can = useCan()
  const manage = can('policies.manage')
  const form = useForm<PolicyInput>({
    resolver: zodResolver(policySchema),
    defaultValues: {
      ...policy,
      passwordMaxAgeDays: policy.passwordMaxAgeDays?.toString() ?? '',
      inactiveUserSuspendDays: policy.inactiveUserSuspendDays?.toString() ?? '',
      allowPassword: policy.allowedAuthMethods.includes('PASSWORD'),
      allowPasskey: policy.allowedAuthMethods.includes('PASSKEY'),
    },
  })
  const { errors, isDirty } = form.formState
  const client = useQueryClient()
  const save = useAction({
    run: ({ allowPassword, allowPasskey, ...input }: PolicyInput) =>
      http.put<SecurityPolicy>('/api/v1/security-policy', {
        ...input,
        passwordMaxAgeDays: input.passwordMaxAgeDays ? +input.passwordMaxAgeDays : undefined,
        inactiveUserSuspendDays: input.inactiveUserSuspendDays
          ? +input.inactiveUserSuspendDays
          : undefined,
        allowedAuthMethods: [allowPassword && 'PASSWORD', allowPasskey && 'PASSKEY'].filter(
          Boolean,
        ),
        version: policy.version,
      }),
    refresh: [['security-policy']],
    done: 'Security policy saved',
    // A stricter policy can ask something of the person who just saved it.
    onDone: () => void client.invalidateQueries({ queryKey: sessionQuery.queryKey }),
    quiet: true,
  })
  const number = (name: FieldPath<PolicyInput>, label: string, hint?: string) => (
    <TextField
      label={label}
      hint={hint}
      type="number"
      inputMode="numeric"
      error={errors[name as keyof PolicyInput]?.message as string | undefined}
      {...form.register(name, { valueAsNumber: true })}
    />
  )
  const list = (
    name: 'passwordBlocklist' | 'allowedScopes' | 'allowedEmailDomains',
    label: string,
    hint: string,
    check?: (entry: string) => string | undefined,
  ) => (
    <Controller
      control={form.control}
      name={name}
      render={({ field }) => (
        <ListInput
          label={label}
          hint={hint}
          value={field.value}
          onChange={field.onChange}
          error={errors[name]?.message}
          {...(check && { check })}
        />
      )}
    />
  )
  return (
    <form
      noValidate
      onSubmit={form.handleSubmit((input) => {
        if (!input.allowPassword && !input.allowPasskey) {
          form.setError('allowPassword', { message: 'Allow at least one way to sign in' })
          return
        }
        save.mutate(input, { onError: (error) => showProblem(error, form) })
      })}
    >
      <fieldset disabled={!manage} className="grid gap-6">
        <legend className="sr-only">Security policy</legend>
        {!manage && (
          <Notice
            tone="info"
            text="You can view this policy. Changing it needs another permission."
          />
        )}
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <Section
          title="Signing in"
          description="Applies to members of this organization from their next sign-in."
        >
          <div className="grid content-start gap-3">
            <p className="text-[13px] font-medium">Accepted first step</p>
            <CheckField label="Password" {...form.register('allowPassword')} />
            <CheckField label="Passkey" {...form.register('allowPasskey')} />
            {errors.allowPassword?.message && (
              <p role="alert" className="text-[13px] text-danger-text">
                {errors.allowPassword.message}
              </p>
            )}
          </div>
          <SelectField
            label="Second factor"
            hint="Members without one are asked to set it up at their next sign-in."
            {...form.register('mfaRequirement')}
          >
            <option value="OPTIONAL">Members decide</option>
            <option value="ADMINISTRATORS">Required for administrators</option>
            <option value="EVERYONE">Required for everyone</option>
          </SelectField>
          {number('maxFailedLogins', 'Failed attempts before a lockout')}
          {number('lockoutMinutes', 'Lockout in minutes')}
        </Section>
        <Section
          title="Passwords"
          description="Common and leaked passwords are always refused, whatever is set here."
        >
          {number('passwordMinLength', 'Minimum length')}
          {number('passwordHistoryCount', 'Previous passwords that cannot be reused')}
          <TextField
            label="Expires after days (optional)"
            hint="Regular changes are not recommended without a sign of compromise."
            inputMode="numeric"
            error={errors.passwordMaxAgeDays?.message}
            {...form.register('passwordMaxAgeDays')}
          />
          {list(
            'passwordBlocklist',
            'Words to refuse',
            'Such as product names. Passwords containing them are refused.',
            (entry) =>
              entry.length < 3 || entry.length > 64 ? 'Use 3 to 64 characters' : undefined,
          )}
        </Section>
        <Section title="Sessions" description="Limits apply to new and existing sessions.">
          {number('sessionLifetimeMinutes', 'Longest session in minutes')}
          {number('idleTimeoutMinutes', 'End after minutes without activity')}
          {number(
            'stepUpWindowMinutes',
            'Ask again after minutes',
            'How long an identity confirmation counts for sensitive changes.',
          )}
        </Section>
        <Section title="Members" description="How people join and how long access lasts unused.">
          <CheckField
            label="People may register themselves"
            hint="They join as members without any administrative role."
            {...form.register('selfRegistrationEnabled')}
          />
          {list(
            'allowedEmailDomains',
            'Email domains that may register',
            'Leave empty to accept every domain.',
            (entry) =>
              /^([a-z0-9]([a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}$/.test(entry)
                ? undefined
                : 'Enter a lowercase domain such as example.com',
          )}
          {number('invitationExpiryHours', 'Invitations expire after hours')}
          <TextField
            label="Suspend after unused days (optional)"
            inputMode="numeric"
            hint="Owners are never suspended automatically."
            error={errors.inactiveUserSuspendDays?.message}
            {...form.register('inactiveUserSuspendDays')}
          />
        </Section>
        <Section title="Applications and records" description="Limits for clients and history.">
          {list(
            'allowedScopes',
            'Scopes clients may be given',
            'Clients cannot be registered with anything else.',
            (entry) =>
              /^[a-z][a-z0-9_.-]{1,99}$/.test(entry)
                ? undefined
                : 'Use lowercase letters, digits, dots, hyphens and underscores',
          )}
          {number('auditRetentionDays', 'Keep audit events for days')}
        </Section>
        {manage && (
          <div className="sticky bottom-0 -mx-1 flex justify-end border-t border-line bg-bg px-1 py-4">
            <Button type="submit" variant="primary" busy={save.isPending} disabled={!isDirty}>
              Save security policy
            </Button>
          </div>
        )}
      </fieldset>
    </form>
  )
}
