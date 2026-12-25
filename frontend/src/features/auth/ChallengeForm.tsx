import { useMutation } from '@tanstack/react-query'
import { Fingerprint } from 'lucide-react'
import { useState } from 'react'
import { Button } from '@/components/Button'
import { Notice } from '@/components/Feedback'
import { TextField } from '@/components/Field'
import { AuthPage, linkStyle } from '@/layouts/AuthLayout'
import { hasCode, messageOf } from '@/services/problems'
import { auth } from '@/services/session'
import type { AuthMethod, LoginResult } from '@/services/types'
import { passkeyProblem, passkeysSupported } from '@/services/webauthn'

/** The second step of a sign-in, for accounts with an authenticator app or a passkey. */
export function ChallengeForm({
  methods,
  onDone,
  onRestart,
}: {
  methods: AuthMethod[]
  onDone: (result: LoginResult) => void
  onRestart: (reason?: string) => void
}) {
  const [recovery, setRecovery] = useState(false)
  const [value, setValue] = useState('')
  const answer = useMutation({
    mutationFn: (method: AuthMethod) =>
      method === 'PASSKEY' ? auth.answerWithPasskey() : auth.loginWithCode(method, value.trim()),
    onSuccess: onDone,
    onError: (error) => {
      if (hasCode(error, 'login_expired')) onRestart(messageOf(error))
    },
  })

  const code = methods.includes('TOTP') || recovery
  const passkey = methods.includes('PASSKEY') && passkeysSupported()
  const canRecover = methods.includes('RECOVERY_CODE') && !recovery
  return (
    <AuthPage
      title="Confirm it is you"
      description={
        recovery
          ? 'Enter one of the recovery codes you saved. Each code works once.'
          : code
            ? 'Enter the current code from your authenticator app.'
            : 'Use the passkey on your account to finish signing in.'
      }
      footer={
        <>
          {canRecover && (
            <p>
              <button
                type="button"
                className={linkStyle}
                onClick={() => {
                  setRecovery(true)
                  setValue('')
                  answer.reset()
                }}
              >
                Use a recovery code
              </button>
            </p>
          )}
          <p>
            <button type="button" className={linkStyle} onClick={() => onRestart()}>
              Start again
            </button>
          </p>
        </>
      }
    >
      {answer.error && (
        <Notice tone="danger" text={passkeyProblem(answer.error) ?? messageOf(answer.error)} />
      )}
      {code && (
        <form
          className="grid gap-4"
          onSubmit={(event) => {
            event.preventDefault()
            answer.mutate(recovery ? 'RECOVERY_CODE' : 'TOTP')
          }}
        >
          <TextField
            key={recovery ? 'recovery' : 'totp'}
            label={recovery ? 'Recovery code' : 'Authenticator code'}
            autoComplete="one-time-code"
            inputMode={recovery ? 'text' : 'numeric'}
            // oxlint-disable-next-line jsx-a11y/no-autofocus
            autoFocus
            required
            value={value}
            onChange={(event) => setValue(event.target.value)}
          />
          <Button type="submit" variant="primary" busy={answer.isPending}>
            Continue
          </Button>
        </form>
      )}
      {passkey && !recovery && (
        <Button
          icon={Fingerprint}
          variant={code ? 'secondary' : 'primary'}
          disabled={answer.isPending}
          onClick={() => answer.mutate('PASSKEY')}
        >
          Use a passkey
        </Button>
      )}
    </AuthPage>
  )
}
