import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Tag } from '@/components/Badge'
import { Button } from '@/components/Button'
import { ErrorState, Notice, Spinner } from '@/components/Feedback'
import { TextField } from '@/components/Field'
import { Facts, Panel } from '@/components/Panel'
import { Time } from '@/components/Time'
import { displayName } from '@/features/auth/passwordForm'
import { useAction } from '@/hooks/useAction'
import { useSession } from '@/hooks/useSession'
import { http } from '@/services/http'
import { showProblem } from '@/services/problems'
import { queries } from '@/services/queries'
import { sessionQuery } from '@/services/session'
import type { Profile } from '@/services/types'
import { AccountHeader } from './AccountHeader'

export function ProfilePage() {
  const profile = useQuery(queries.profile)
  return (
    <>
      <AccountHeader />
      {profile.isError ? (
        <ErrorState error={profile.error} retry={() => void profile.refetch()} />
      ) : profile.data ? (
        <div className="grid items-start gap-6 lg:grid-cols-2">
          <div className="grid gap-6">
            <NamePanel key={profile.data.displayName} name={profile.data.displayName} />
            <EmailPanel current={profile.data.email} />
          </div>
          <MembershipPanel profile={profile.data} />
        </div>
      ) : (
        <Spinner />
      )}
    </>
  )
}

const nameSchema = z.object({ displayName })

function NamePanel({ name }: { name: string }) {
  const client = useQueryClient()
  const form = useForm({
    resolver: zodResolver(nameSchema),
    defaultValues: { displayName: name },
  })
  const { errors, isDirty } = form.formState
  const save = useAction({
    run: (input: { displayName: string }) => http.patch<Profile>('/api/v1/me', input),
    refresh: [['me', 'profile']],
    done: 'Name saved',
    onDone: () => void client.invalidateQueries({ queryKey: sessionQuery.queryKey }),
    quiet: true,
  })
  return (
    <Panel title="Name">
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) =>
          save.mutate(input, { onError: (error) => showProblem(error, form) }),
        )}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <TextField
          label="Your name"
          hint="Shown in every organization and shared with applications you sign in to."
          autoComplete="name"
          error={errors.displayName?.message}
          {...form.register('displayName')}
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
  )
}

const emailSchema = z.object({ email: z.email('Enter a valid email address') })

/** Says the same whether or not another account uses the address, so it cannot be probed. */
function EmailPanel({ current }: { current: string }) {
  const form = useForm({ resolver: zodResolver(emailSchema), defaultValues: { email: '' } })
  const { errors } = form.formState
  const change = useAction({
    run: (input: { email: string }) => http.post('/api/v1/me/email', input),
    onDone: () => form.reset(),
    quiet: true,
  })
  return (
    <Panel title="Email address" description={`You sign in as ${current}.`}>
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) =>
          change.mutate(input, { onError: (error) => showProblem(error, form) }),
        )}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        {change.isSuccess && (
          <Notice
            tone="success"
            title="Check your inbox"
            text={`We sent a message to ${change.variables.email}. Your address changes once you follow the link in it.`}
          />
        )}
        <TextField
          label="New email address"
          type="email"
          autoComplete="email"
          error={errors.email?.message}
          {...form.register('email')}
        />
        <Button type="submit" className="justify-self-start" busy={change.isPending}>
          Change address
        </Button>
      </form>
    </Panel>
  )
}

function MembershipPanel({ profile }: { profile: Profile }) {
  const { organization, roles } = useSession()
  return (
    <Panel title={`In ${organization.name}`} description="Managed by your administrators.">
      <Facts
        items={[
          ['Job title', profile.jobTitle],
          ['Department', profile.department],
          [
            'Roles',
            roles.length > 0 ? (
              <span key="roles" className="flex flex-wrap gap-1">
                {roles.map((role) => (
                  <Tag key={role}>{role}</Tag>
                ))}
              </span>
            ) : (
              'None'
            ),
          ],
          ['Account created', <Time key="created" at={profile.createdAt} />],
        ]}
      />
    </Panel>
  )
}
