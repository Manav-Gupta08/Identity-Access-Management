import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Fingerprint } from 'lucide-react'
import { useEffect, useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link, useSearchParams } from 'react-router'
import { z } from 'zod'
import { Button } from '@/components/Button'
import { Notice, Spinner } from '@/components/Feedback'
import { PasswordField, TextField } from '@/components/Field'
import { useEnter } from '@/hooks/useSession'
import { AuthPage, linkStyle } from '@/layouts/AuthLayout'
import { hasCode, messageOf } from '@/services/problems'
import { auth, loginInfoQuery, safeContinue, sessionQuery } from '@/services/session'
import type { AuthMethod, LoginResult } from '@/services/types'
import { passkeyProblem, passkeysSupported } from '@/services/webauthn'
import { ChallengeForm } from './ChallengeForm'
import { ResendVerification } from './ResendVerification'

const schema = z.object({
  email: z.email('Enter your email address'),
  password: z.string().min(1, 'Enter your password'),
})
type Credentials = z.infer<typeof schema>

export function LoginPage() {
  const [params] = useSearchParams()
  const target = safeContinue(params.get('continue'))
  const slug = params.get('organization') ?? undefined
  // Reauthentication is asked for by applications that want a fresh sign-in, so an existing
  // session must not skip this page then.
  const fresh = target.startsWith('/oauth2/')
  const enter = useEnter()
  const session = useQuery(sessionQuery)
  const organization = useQuery({ ...loginInfoQuery(slug ?? ''), enabled: Boolean(slug) })
  const [methods, setMethods] = useState<AuthMethod[]>()
  const [notice, setNotice] = useState<string>()

  const current = session.data?.authenticated ? session.data : undefined
  const unfinished =
    current !== undefined &&
    current.requiredActions.length > 0 &&
    (!slug || current.organization.slug === slug)
  const signedIn = current !== undefined && (!fresh || unfinished)
  useEffect(() => {
    if (signedIn) void enter(target)
  }, [signedIn, target, enter])

  function proceed(result: LoginResult) {
    if (result.status === 'CHALLENGE_REQUIRED') setMethods(result.methods ?? [])
    else void enter(target)
  }

  if (session.isPending || signedIn || organization.isLoading) return <Spinner />
  if (methods) {
    return (
      <ChallengeForm
        methods={methods}
        onDone={proceed}
        onRestart={(reason) => {
          setMethods(undefined)
          setNotice(reason)
        }}
      />
    )
  }
  const info = organization.data
  return (
    <AuthPage
      title={info ? `Sign in to ${info.name}` : 'Sign in'}
      footer={
        <>
          {info?.selfRegistration && (
            <p>
              New here?{' '}
              <Link
                className={linkStyle}
                to={`/register/member?organization=${encodeURIComponent(info.slug)}`}
              >
                Join {info.name}
              </Link>
            </p>
          )}
          {!slug && session.data?.registrationEnabled && (
            <p>
              Setting up a team?{' '}
              <Link className={linkStyle} to="/register">
                Create an organization
              </Link>
            </p>
          )}
        </>
      }
    >
      {notice && <Notice tone="warning" text={notice} />}
      <CredentialsForm
        {...(slug && { organization: slug })}
        passwordAllowed={info?.passwordAllowed ?? true}
        passkeyAllowed={info?.passkeyAllowed ?? true}
        onDone={proceed}
      />
    </AuthPage>
  )
}

function CredentialsForm({
  organization,
  passwordAllowed,
  passkeyAllowed,
  onDone,
}: {
  organization?: string
  passwordAllowed: boolean
  passkeyAllowed: boolean
  onDone: (result: LoginResult) => void
}) {
  const form = useForm<Credentials>({
    resolver: zodResolver(schema),
    defaultValues: { email: '', password: '' },
  })
  const password = useMutation({
    mutationFn: (input: Credentials) => auth.login(input.email, input.password, organization),
    onSuccess: onDone,
  })
  const passkey = useMutation({
    mutationFn: () => auth.loginWithPasskey(organization),
    onSuccess: onDone,
  })
  const error = password.error ?? passkey.error
  const { errors } = form.formState
  const busy = password.isPending || passkey.isPending

  return (
    <>
      {error &&
        (hasCode(error, 'email_not_verified') ? (
          <ResendVerification email={form.getValues('email')} />
        ) : (
          <Notice tone="danger" text={passkeyProblem(error) ?? messageOf(error)} />
        ))}
      {passwordAllowed && (
        <form
          noValidate
          className="grid gap-4"
          onSubmit={form.handleSubmit((input) => {
            passkey.reset()
            password.mutate(input)
          })}
        >
          <TextField
            label="Email"
            type="email"
            autoComplete="username"
            error={errors.email?.message}
            {...form.register('email')}
          />
          <div className="relative">
            <PasswordField
              label="Password"
              autoComplete="current-password"
              error={errors.password?.message}
              {...form.register('password')}
            />
            <Link
              to="/forgot-password"
              className={`absolute top-0 right-0 text-[13px] ${linkStyle}`}
            >
              Forgot password?
            </Link>
          </div>
          <Button type="submit" variant="primary" busy={password.isPending} disabled={busy}>
            Sign in
          </Button>
        </form>
      )}
      {passkeyAllowed && passkeysSupported() && (
        <Button
          icon={Fingerprint}
          variant={passwordAllowed ? 'secondary' : 'primary'}
          busy={passkey.isPending}
          disabled={busy}
          onClick={() => {
            password.reset()
            passkey.mutate()
          }}
        >
          Sign in with a passkey
        </Button>
      )}
    </>
  )
}
