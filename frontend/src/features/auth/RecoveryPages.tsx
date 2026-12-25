import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { Link } from 'react-router'
import { z } from 'zod'
import { Button, ButtonLink } from '@/components/Button'
import { Notice } from '@/components/Feedback'
import { PasswordField, TextField } from '@/components/Field'
import { useLinkToken } from '@/hooks/useLinkToken'
import { AuthPage, linkStyle } from '@/layouts/AuthLayout'
import { http } from '@/services/http'
import { showProblem } from '@/services/problems'
import { newPassword, PASSWORD_HINT } from './passwordForm'

const emailSchema = z.object({ email: z.email('Enter your email address') })
const passwordSchema = z.object({ password: newPassword })

export function ForgotPasswordPage() {
  const form = useForm({ resolver: zodResolver(emailSchema), defaultValues: { email: '' } })
  const send = useMutation({
    mutationFn: (input: { email: string }) => http.post('/api/v1/auth/password/forgot', input),
    onError: (error) => showProblem(error, form),
  })
  const { errors } = form.formState
  if (send.isSuccess) {
    return (
      <AuthPage
        title="Check your inbox"
        description={`If ${send.variables.email} belongs to an account, a reset link is on its way.`}
      >
        <ButtonLink to="/login">Back to sign in</ButtonLink>
      </AuthPage>
    )
  }
  return (
    <AuthPage
      title="Reset your password"
      description="Enter the address you sign in with. We send a link that lets you choose a new password."
      footer={
        <Link className={linkStyle} to="/login">
          Back to sign in
        </Link>
      }
    >
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) => send.mutate(input))}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <TextField
          label="Email"
          type="email"
          autoComplete="username"
          error={errors.email?.message}
          {...form.register('email')}
        />
        <Button type="submit" variant="primary" busy={send.isPending}>
          Send reset link
        </Button>
      </form>
    </AuthPage>
  )
}

export function ResetPasswordPage() {
  const { token, params } = useLinkToken()
  // Accounts created by an administrator start here: choosing a password activates them.
  const activating = params.has('activate')
  const form = useForm({ resolver: zodResolver(passwordSchema), defaultValues: { password: '' } })
  const reset = useMutation({
    mutationFn: (input: { password: string }) =>
      http.post('/api/v1/auth/password/reset', { token, ...input }),
    onError: (error) => showProblem(error, form),
  })
  const { errors } = form.formState
  if (reset.isSuccess) {
    return (
      <AuthPage
        title={activating ? 'Your account is ready' : 'Password changed'}
        description={
          activating
            ? 'Sign in with your new password.'
            : 'You were signed out everywhere. Sign in with your new password.'
        }
      >
        <ButtonLink to="/login" variant="primary">
          Sign in
        </ButtonLink>
      </AuthPage>
    )
  }
  if (!token) {
    return (
      <AuthPage
        title="This link is incomplete"
        description="Open the link from the email again, or request a new one."
      >
        <ButtonLink to="/forgot-password">Request a new link</ButtonLink>
      </AuthPage>
    )
  }
  return (
    <AuthPage title={activating ? 'Activate your account' : 'Choose a new password'}>
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) => reset.mutate(input))}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <PasswordField
          label="New password"
          autoComplete="new-password"
          hint={PASSWORD_HINT}
          error={errors.password?.message}
          {...form.register('password')}
        />
        <Button type="submit" variant="primary" busy={reset.isPending}>
          {activating ? 'Activate account' : 'Change password'}
        </Button>
      </form>
    </AuthPage>
  )
}
