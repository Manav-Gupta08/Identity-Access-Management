import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link, useSearchParams } from 'react-router'
import { z } from 'zod'
import { Button, ButtonLink } from '@/components/Button'
import { Notice, Spinner } from '@/components/Feedback'
import { PasswordField, TextField } from '@/components/Field'
import { organizationSchema, slugify } from '@/features/organizations/organizationForm'
import { AuthPage, linkStyle } from '@/layouts/AuthLayout'
import { http } from '@/services/http'
import { showProblem } from '@/services/problems'
import { loginInfoQuery, sessionQuery } from '@/services/session'
import { displayName, newPassword, PASSWORD_HINT } from './passwordForm'

const personSchema = z.object({
  displayName,
  email: z.email('Enter a valid email address'),
  password: newPassword,
})
type Person = z.infer<typeof personSchema>

const ownerSchema = personSchema.extend({
  organizationName: organizationSchema.shape.name,
  organizationSlug: organizationSchema.shape.slug,
})
type Owner = z.infer<typeof ownerSchema>

/** Says the same whether or not the address already had an account, so it cannot be probed. */
function CheckInbox({ email }: { email: string }) {
  return (
    <AuthPage
      title="Check your inbox"
      description={
        <>
          We sent a message to <strong className="font-medium text-text">{email}</strong>. Follow
          the link in it to finish.
        </>
      }
    >
      <ButtonLink to="/login">Back to sign in</ButtonLink>
    </AuthPage>
  )
}

const haveAccount = (
  <p>
    Already have an account?{' '}
    <Link className={linkStyle} to="/login">
      Sign in
    </Link>
  </p>
)

export function RegisterPage() {
  const session = useQuery(sessionQuery)
  const [sentTo, setSentTo] = useState<string>()
  const form = useForm<Owner>({
    resolver: zodResolver(ownerSchema),
    defaultValues: {
      displayName: '',
      email: '',
      password: '',
      organizationName: '',
      organizationSlug: '',
    },
  })
  const register = useMutation({
    mutationFn: (input: Owner) => http.post('/api/v1/auth/register', input),
    onSuccess: (_, input) => setSentTo(input.email),
    onError: (error) => showProblem(error, form),
  })
  const { errors, dirtyFields } = form.formState

  if (session.isPending) return <Spinner />
  if (sentTo) return <CheckInbox email={sentTo} />
  if (!session.data?.registrationEnabled) {
    return (
      <AuthPage
        title="Registration is closed"
        description="New organizations cannot be created here. Ask an administrator for an invitation."
        footer={haveAccount}
      />
    )
  }
  return (
    <AuthPage
      title="Create an organization"
      description="You become its owner and can invite others afterwards."
      footer={haveAccount}
    >
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) => register.mutate(input))}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <TextField
          label="Organization name"
          autoComplete="organization"
          error={errors.organizationName?.message}
          {...form.register('organizationName', {
            onChange: (event) => {
              if (!dirtyFields.organizationSlug) {
                form.setValue('organizationSlug', slugify(event.target.value))
              }
            },
          })}
        />
        <TextField
          label="Organization identifier"
          hint="Appears in sign-in links and cannot be changed later."
          autoComplete="off"
          error={errors.organizationSlug?.message}
          {...form.register('organizationSlug')}
        />
        <TextField
          label="Your name"
          autoComplete="name"
          error={errors.displayName?.message}
          {...form.register('displayName')}
        />
        <TextField
          label="Email"
          type="email"
          autoComplete="username"
          error={errors.email?.message}
          {...form.register('email')}
        />
        <PasswordField
          label="Password"
          autoComplete="new-password"
          hint={PASSWORD_HINT}
          error={errors.password?.message}
          {...form.register('password')}
        />
        <Button type="submit" variant="primary" busy={register.isPending}>
          Create organization
        </Button>
      </form>
    </AuthPage>
  )
}

export function RegisterMemberPage() {
  const [params] = useSearchParams()
  const slug = params.get('organization') ?? ''
  const organization = useQuery({ ...loginInfoQuery(slug), enabled: slug !== '' })
  const [sentTo, setSentTo] = useState<string>()
  const form = useForm<Person>({
    resolver: zodResolver(personSchema),
    defaultValues: { displayName: '', email: '', password: '' },
  })
  const register = useMutation({
    mutationFn: (input: Person) =>
      http.post('/api/v1/auth/register/member', { ...input, organizationSlug: slug }),
    onSuccess: (_, input) => setSentTo(input.email),
    onError: (error) => showProblem(error, form),
  })
  const { errors } = form.formState

  if (organization.isLoading) return <Spinner />
  if (sentTo) return <CheckInbox email={sentTo} />
  if (!organization.data?.selfRegistration) {
    return (
      <AuthPage
        title="Registration is closed"
        description="This organization adds its members itself. Ask an administrator for an invitation."
        footer={haveAccount}
      />
    )
  }
  return (
    <AuthPage title={`Join ${organization.data.name}`} footer={haveAccount}>
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) => register.mutate(input))}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <TextField
          label="Your name"
          autoComplete="name"
          error={errors.displayName?.message}
          {...form.register('displayName')}
        />
        <TextField
          label="Email"
          type="email"
          autoComplete="username"
          error={errors.email?.message}
          {...form.register('email')}
        />
        <PasswordField
          label="Password"
          autoComplete="new-password"
          hint={PASSWORD_HINT}
          error={errors.password?.message}
          {...form.register('password')}
        />
        <Button type="submit" variant="primary" busy={register.isPending}>
          Create account
        </Button>
      </form>
    </AuthPage>
  )
}
