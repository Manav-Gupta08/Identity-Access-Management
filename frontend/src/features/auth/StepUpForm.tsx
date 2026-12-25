import { useMutation, useQuery } from '@tanstack/react-query'
import { Fingerprint } from 'lucide-react'
import { useState } from 'react'
import { Button } from '@/components/Button'
import { ErrorState, Notice, Spinner } from '@/components/Feedback'
import { PasswordField, TextField } from '@/components/Field'
import { http } from '@/services/http'
import { messageOf } from '@/services/problems'
import { auth } from '@/services/session'
import type { AuthMethod } from '@/services/types'
import { passkeyProblem, passkeysSupported } from '@/services/webauthn'

const names: Record<AuthMethod, string> = {
  PASSWORD: 'Password',
  TOTP: 'Authenticator code',
  RECOVERY_CODE: 'Recovery code',
  PASSKEY: 'Passkey',
}

/** Asks for a fresh proof of identity, using whichever methods the server accepts right now. */
export function StepUpForm({ onDone }: { onDone: () => void }) {
  const methods = useQuery({
    queryKey: ['step-up-methods'],
    queryFn: () => http.get<{ methods: AuthMethod[] }>('/api/v1/auth/step-up'),
    staleTime: 0,
    gcTime: 0,
  })
  const [chosen, setChosen] = useState<AuthMethod>()
  const [value, setValue] = useState('')
  const confirm = useMutation({
    mutationFn: (method: AuthMethod) =>
      method === 'PASSKEY' ? auth.stepUpWithPasskey() : auth.stepUp(method, value.trim()),
    onSuccess: onDone,
  })

  if (methods.isPending) return <Spinner />
  if (methods.isError) {
    return <ErrorState error={methods.error} retry={() => void methods.refetch()} />
  }

  const typed = methods.data.methods.filter((method) => method !== 'PASSKEY')
  const passkey = methods.data.methods.includes('PASSKEY') && passkeysSupported()
  const method = chosen ?? typed[0]
  const error = confirm.error && (passkeyProblem(confirm.error) ?? messageOf(confirm.error))
  if (!method && !passkey) {
    return (
      <Notice
        tone="warning"
        text="This browser cannot use the passkey on your account. Continue on a device that has it."
      />
    )
  }

  return (
    <div className="grid gap-4">
      {error && <Notice tone="danger" text={error} />}
      {method && (
        <form
          className="grid gap-4"
          onSubmit={(event) => {
            event.preventDefault()
            confirm.mutate(method)
          }}
        >
          {method === 'PASSWORD' ? (
            <PasswordField
              key={method}
              label="Password"
              autoComplete="current-password"
              // The person just asked for this dialog, so typing should land here.
              // oxlint-disable-next-line jsx-a11y/no-autofocus
              autoFocus
              required
              value={value}
              onChange={(event) => setValue(event.target.value)}
            />
          ) : (
            <TextField
              key={method}
              label={names[method]}
              autoComplete="one-time-code"
              inputMode={method === 'TOTP' ? 'numeric' : 'text'}
              // oxlint-disable-next-line jsx-a11y/no-autofocus
              autoFocus
              required
              value={value}
              onChange={(event) => setValue(event.target.value)}
            />
          )}
          <Button type="submit" variant="primary" busy={confirm.isPending}>
            Confirm
          </Button>
        </form>
      )}
      {passkey && (
        <Button
          icon={Fingerprint}
          variant={method ? 'secondary' : 'primary'}
          disabled={confirm.isPending}
          onClick={() => confirm.mutate('PASSKEY')}
        >
          Use a passkey
        </Button>
      )}
      {typed.length > 1 && (
        <p className="flex flex-wrap justify-center gap-x-4 gap-y-1">
          {typed
            .filter((other) => other !== method)
            .map((other) => (
              <button
                key={other}
                type="button"
                className="text-[13px] font-medium text-primary-text hover:underline"
                onClick={() => {
                  setChosen(other)
                  setValue('')
                  confirm.reset()
                }}
              >
                Use {names[other].toLowerCase()} instead
              </button>
            ))}
        </p>
      )}
    </div>
  )
}
