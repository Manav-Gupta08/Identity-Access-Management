import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Button, ButtonLink } from '@/components/Button'
import { Notice, Spinner } from '@/components/Feedback'
import { PasswordField, TextField } from '@/components/Field'
import { useLinkToken } from '@/hooks/useLinkToken'
import { AuthPage } from '@/layouts/AuthLayout'
import { http } from '@/services/http'
import { messageOf, showProblem } from '@/services/problems'
import { sessionQuery } from '@/services/session'
import type { InvitationPreview } from '@/services/types'
import { displayName, newPassword, PASSWORD_HINT } from './passwordForm'

const verifyTexts = {
  registration: {
    title: 'Verify your email',
    description: 'Confirm that this address is yours to finish creating your account.',
    action: 'Verify email',
    done: 'Email verified',
    next: 'Your account is ready to use.',
    retry: 'Sign in to have a new verification link sent to you.',
  },
  change: {
    title: 'Confirm your new address',
    description: 'From then on you sign in with the address this link was sent to.',
    action: 'Use this address',
    done: 'Email address changed',
    next: 'Sign in with your new address from now on.',
    retry: 'You can ask for a new link in your profile.',
  },
}

/** Proves an address: the one of a new account, or the one an account is to move to. */
export function VerifyEmailPage() {
  const { token, params } = useLinkToken()
  const client = useQueryClient()
  const text = verifyTexts[params.has('change') ? 'change' : 'registration']
  // A button instead of an automatic call: mail scanners open links and would use the token up.
  const verify = useMutation({
    mutationFn: () => http.post('/api/v1/auth/email/verify', { token }),
    onSuccess: () => client.invalidateQueries({ queryKey: sessionQuery.queryKey }),
  })
  if (verify.isSuccess) {
    return (
      <AuthPage title={text.done} description={text.next}>
        <ButtonLink to="/login" variant="primary">
          {params.has('change') ? 'Continue' : 'Sign in'}
        </ButtonLink>
      </AuthPage>
    )
  }
  if (!token || verify.isError) {
    return (
      <AuthPage
        title="This link does not work"
        description={
          verify.error
            ? messageOf(verify.error)
            : 'It is incomplete. Open the link from the email again.'
        }
      >
        <p className="text-muted">{text.retry}</p>
        <ButtonLink to="/login">Go to sign in</ButtonLink>
      </AuthPage>
    )
  }
  return (
    <AuthPage title={text.title} description={text.description}>
      <Button variant="primary" busy={verify.isPending} onClick={() => verify.mutate()}>
        {text.action}
      </Button>
    </AuthPage>
  )
}

export function InvitationPage() {
  const { token } = useLinkToken()
  const invitation = useQuery({
    queryKey: ['invitation', token],
    queryFn: () => http.post<InvitationPreview>('/api/v1/auth/invitations/preview', { token }),
    enabled: Boolean(token),
    retry: false,
    staleTime: Infinity,
  })
  if (invitation.isLoading) return <Spinner />
  if (!token || !invitation.data) {
    return (
      <AuthPage
        title="This invitation does not work"
        description={
          invitation.error
            ? `${messageOf(invitation.error)}. Ask the person who invited you for a new one.`
            : 'The link is incomplete. Open it from the email again.'
        }
      >
        <ButtonLink to="/login">Go to sign in</ButtonLink>
      </AuthPage>
    )
  }
  return <AcceptInvitation token={token} invitation={invitation.data} />
}

const newAccount = z.object({ displayName, password: newPassword })
const existingAccount = z.object({
  displayName: z.string(),
  password: z.string().min(1, 'Enter your password'),
})
type Answer = z.infer<typeof newAccount>

function AcceptInvitation({ token, invitation }: { token: string; invitation: InvitationPreview }) {
  const { accountExists, email, organizationName, organizationSlug } = invitation
  const form = useForm<Answer>({
    resolver: zodResolver(accountExists ? existingAccount : newAccount),
    defaultValues: { displayName: '', password: '' },
  })
  const accept = useMutation({
    mutationFn: ({ displayName: name, password }: Answer) =>
      http.post('/api/v1/auth/invitations/accept', {
        token,
        password,
        ...(!accountExists && { displayName: name }),
      }),
    onError: (error) => showProblem(error, form),
  })
  const { errors } = form.formState
  if (accept.isSuccess) {
    return (
      <AuthPage
        title={`Welcome to ${organizationName}`}
        description="Your membership is active. Sign in to continue."
      >
        <ButtonLink
          to={`/login?organization=${encodeURIComponent(organizationSlug)}`}
          variant="primary"
        >
          Sign in
        </ButtonLink>
      </AuthPage>
    )
  }
  return (
    <AuthPage
      title={`Join ${organizationName}`}
      description={
        accountExists
          ? 'You already have an account. Enter its password to accept.'
          : 'Choose a name and password to create your account.'
      }
    >
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) => accept.mutate(input))}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <TextField label="Email" type="email" autoComplete="username" value={email} readOnly />
        {!accountExists && (
          <TextField
            label="Your name"
            autoComplete="name"
            error={errors.displayName?.message}
            {...form.register('displayName')}
          />
        )}
        <PasswordField
          label="Password"
          autoComplete={accountExists ? 'current-password' : 'new-password'}
          hint={accountExists ? undefined : PASSWORD_HINT}
          error={errors.password?.message}
          {...form.register('password')}
        />
        <Button type="submit" variant="primary" busy={accept.isPending}>
          Accept invitation
        </Button>
      </form>
    </AuthPage>
  )
}
