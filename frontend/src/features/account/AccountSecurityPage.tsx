import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Fingerprint, Plus, ShieldCheck, Smartphone } from 'lucide-react'
import { toDataURL } from 'qrcode'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { useSearchParams } from 'react-router'
import { z } from 'zod'
import { Status } from '@/components/Badge'
import { Button } from '@/components/Button'
import { CodeBlock, Copyable } from '@/components/Copy'
import { ConfirmDialog, Dialog, DialogActions } from '@/components/Dialog'
import { ErrorState, Notice, Spinner } from '@/components/Feedback'
import { PasswordField, TextField } from '@/components/Field'
import { Panel } from '@/components/Panel'
import { Time } from '@/components/Time'
import { newPassword, PASSWORD_HINT } from '@/features/auth/passwordForm'
import { useAction } from '@/hooks/useAction'
import { useEnter, useSession } from '@/hooks/useSession'
import { plural } from '@/services/format'
import { http } from '@/services/http'
import { messageOf, showProblem } from '@/services/problems'
import { queries } from '@/services/queries'
import { safeContinue, sessionQuery } from '@/services/session'
import type { FactorOverview, Passkey } from '@/services/types'
import { createPasskey, passkeyProblem, passkeysSupported } from '@/services/webauthn'
import { AccountHeader } from './AccountHeader'

const refresh = [['me', 'factors'], ['me', 'profile'], ['members']]

export function AccountSecurityPage() {
  const { requiredActions } = useSession()
  const [params] = useSearchParams()
  const target = params.get('continue')
  const enter = useEnter()
  const factors = useQuery(queries.factors)
  const [codes, setCodes] = useState<string[]>()
  const changePassword = requiredActions.includes('CHANGE_PASSWORD')
  const enroll = requiredActions.includes('ENROLL_MFA')
  return (
    <>
      <AccountHeader />
      <div className="grid gap-6">
        {changePassword && (
          <Notice
            tone="warning"
            title="Choose a new password"
            text="Your organization requires a new password before you can continue."
          />
        )}
        {!changePassword && enroll && (
          <Notice
            tone="warning"
            title="Set up a second factor"
            text="Your organization requires one. Add an authenticator app or a passkey to continue."
          />
        )}
        {target && requiredActions.length === 0 && (
          <Notice tone="success" title="Your account is ready">
            <div className="mt-1.5">
              <Button size="sm" variant="primary" onClick={() => void enter(safeContinue(target))}>
                Continue
              </Button>
            </div>
          </Notice>
        )}
        {!changePassword &&
          (factors.isError ? (
            <ErrorState error={factors.error} retry={() => void factors.refetch()} />
          ) : factors.data ? (
            <Factors factors={factors.data} settingUp={enroll} onCodes={setCodes} />
          ) : (
            <Spinner />
          ))}
        {(changePassword || !enroll) && <PasswordPanel />}
      </div>
      {codes && <RecoveryCodesDialog codes={codes} onClose={() => setCodes(undefined)} />}
    </>
  )
}

function Factors({
  factors,
  settingUp,
  onCodes,
}: {
  factors: FactorOverview
  settingUp: boolean
  onCodes: (codes: string[] | undefined) => void
}) {
  const client = useQueryClient()
  const [dialog, setDialog] = useState<'totp' | 'passkey'>()
  const [removing, setRemoving] = useState<Passkey | 'totp'>()
  const reload = () => void client.invalidateQueries({ queryKey: sessionQuery.queryKey })
  const enabled = factors.totpEnabled || factors.passkeys.length > 0

  const remove = useAction({
    run: (factor: Passkey | 'totp') =>
      http.delete(
        factor === 'totp' ? '/api/v1/me/mfa/totp' : `/api/v1/me/mfa/passkeys/${factor.id}`,
      ),
    refresh,
    done: (_, factor) =>
      factor === 'totp' ? 'Authenticator app removed' : `Passkey “${factor.label}” removed`,
    onDone: () => {
      setRemoving(undefined)
      reload()
    },
    quiet: true,
  })
  const regenerate = useAction({
    run: () => http.post<{ recoveryCodes: string[] }>('/api/v1/me/mfa/recovery-codes'),
    refresh: [['me', 'factors']],
    onDone: ({ recoveryCodes }) => onCodes(recoveryCodes),
  })
  const added = (codes?: string[]) => {
    setDialog(undefined)
    if (codes?.length) onCodes(codes)
    reload()
  }

  return (
    <>
      <Panel
        title="Second factors"
        description={
          enabled ? (
            <Status tone="success">Your account needs more than a password</Status>
          ) : (
            <Status tone="warning">Your password is the only protection</Status>
          )
        }
      >
        <ul className="divide-y divide-line">
          <li className="flex flex-wrap items-center justify-between gap-4 pb-4">
            <div className="flex min-w-0 flex-1 basis-64 gap-3">
              <Smartphone className="mt-0.5 size-4.5 shrink-0 text-muted" aria-hidden />
              <div>
                <p className="font-medium">Authenticator app</p>
                <p className="text-[13px] text-muted">
                  {factors.totpEnabled
                    ? 'Asks for a six-digit code when you sign in with your password.'
                    : 'Use an app that shows a new six-digit code every 30 seconds.'}
                </p>
              </div>
            </div>
            {factors.totpEnabled ? (
              <Button
                size="sm"
                onClick={() => {
                  remove.reset()
                  setRemoving('totp')
                }}
              >
                Remove
              </Button>
            ) : (
              <Button
                size="sm"
                variant={settingUp ? 'primary' : 'secondary'}
                onClick={() => setDialog('totp')}
              >
                Set up
              </Button>
            )}
          </li>
          <li className="py-4">
            <div className="flex flex-wrap items-center justify-between gap-4">
              <div className="flex min-w-0 flex-1 basis-64 gap-3">
                <Fingerprint className="mt-0.5 size-4.5 shrink-0 text-muted" aria-hidden />
                <div>
                  <p className="font-medium">Passkeys</p>
                  <p className="text-[13px] text-muted">
                    Sign in with your fingerprint, face or device PIN. Works only on this site, so
                    it cannot be phished.
                  </p>
                </div>
              </div>
              <Button
                size="sm"
                icon={Plus}
                disabled={!passkeysSupported()}
                title={passkeysSupported() ? undefined : 'This browser does not support passkeys'}
                onClick={() => setDialog('passkey')}
              >
                Add passkey
              </Button>
            </div>
            {factors.passkeys.length > 0 && (
              <ul className="mt-3 grid gap-2 sm:pl-7.5">
                {factors.passkeys.map((passkey) => (
                  <li
                    key={passkey.id}
                    className="flex items-center justify-between gap-4 rounded-md border border-line bg-elevated py-2 pr-2 pl-3.5"
                  >
                    <span className="min-w-0">
                      <span className="block truncate font-medium">{passkey.label}</span>
                      <span className="block text-[13px] text-muted">
                        {passkey.synced ? 'Synced between your devices' : 'Stays on one device'} ·
                        last used <Time at={passkey.lastUsedAt} />
                      </span>
                    </span>
                    <Button
                      size="sm"
                      variant="ghost"
                      aria-label={`Remove passkey ${passkey.label}`}
                      onClick={() => {
                        remove.reset()
                        setRemoving(passkey)
                      }}
                    >
                      Remove
                    </Button>
                  </li>
                ))}
              </ul>
            )}
          </li>
          {enabled && (
            <li className="flex flex-wrap items-center justify-between gap-4 pt-4">
              <div className="flex min-w-0 flex-1 basis-64 gap-3">
                <ShieldCheck className="mt-0.5 size-4.5 shrink-0 text-muted" aria-hidden />
                <div>
                  <p className="font-medium">Recovery codes</p>
                  <p className="text-[13px] text-muted">
                    {plural(factors.recoveryCodesRemaining, 'unused code')} for when you lose your
                    other factors.
                  </p>
                </div>
              </div>
              <Button size="sm" busy={regenerate.isPending} onClick={() => regenerate.mutate()}>
                Create new codes
              </Button>
            </li>
          )}
        </ul>
      </Panel>
      {dialog === 'totp' && <TotpDialog onClose={() => setDialog(undefined)} onDone={added} />}
      {dialog === 'passkey' && (
        <PasskeyDialog onClose={() => setDialog(undefined)} onDone={added} />
      )}
      {removing && (
        <ConfirmDialog
          title={
            removing === 'totp'
              ? 'Remove the authenticator app?'
              : `Remove passkey “${removing.label}”?`
          }
          action="Remove"
          danger
          busy={remove.isPending}
          error={remove.error ? messageOf(remove.error) : undefined}
          onConfirm={() => remove.mutate(removing)}
          onClose={() => setRemoving(undefined)}
        >
          <p>
            {removing === 'totp'
              ? 'Codes from the app stop working. You can set it up again at any time.'
              : 'It stops working here. Delete it from your device or password manager as well.'}
          </p>
        </ConfirmDialog>
      )}
    </>
  )
}

function TotpDialog({
  onClose,
  onDone,
}: {
  onClose: () => void
  onDone: (codes?: string[]) => void
}) {
  const [code, setCode] = useState('')
  const enrollment = useQuery({
    queryKey: ['totp-enrollment'],
    queryFn: async () => {
      const { secret, uri } = await http.post<{ secret: string; uri: string }>(
        '/api/v1/me/mfa/totp',
      )
      return { secret, image: await toDataURL(uri, { margin: 2, width: 208 }) }
    },
    // Each request starts a new enrollment, so it must neither repeat nor be remembered.
    staleTime: Infinity,
    gcTime: 0,
    retry: false,
  })
  const confirm = useAction({
    run: () =>
      http.post<{ recoveryCodes: string[] }>('/api/v1/me/mfa/totp/confirm', { code: code.trim() }),
    refresh,
    done: 'Authenticator app added',
    onDone: ({ recoveryCodes }) => onDone(recoveryCodes),
    quiet: true,
  })
  return (
    <Dialog title="Set up an authenticator app" onClose={onClose}>
      {enrollment.isError ? (
        <Notice tone="danger" text={messageOf(enrollment.error)} />
      ) : !enrollment.data ? (
        <Spinner />
      ) : (
        <form
          className="grid gap-5"
          onSubmit={(event) => {
            event.preventDefault()
            confirm.mutate()
          }}
        >
          <p className="text-muted">Scan this code with the app, or enter the key by hand.</p>
          <img
            src={enrollment.data.image}
            alt="QR code for the authenticator app"
            width={208}
            height={208}
            className="justify-self-center rounded-md"
          />
          <div className="justify-self-center">
            <Copyable value={enrollment.data.secret} label="key" />
          </div>
          {confirm.error && <Notice tone="danger" text={messageOf(confirm.error)} />}
          <TextField
            label="Code from the app"
            inputMode="numeric"
            autoComplete="one-time-code"
            required
            value={code}
            onChange={(event) => setCode(event.target.value)}
          />
          <DialogActions>
            <Button onClick={onClose}>Cancel</Button>
            <Button type="submit" variant="primary" busy={confirm.isPending}>
              Finish set-up
            </Button>
          </DialogActions>
        </form>
      )}
    </Dialog>
  )
}

function PasskeyDialog({
  onClose,
  onDone,
}: {
  onClose: () => void
  onDone: (codes?: string[]) => void
}) {
  const [label, setLabel] = useState('')
  const add = useAction({
    run: async () => {
      const options = await http.post<Record<string, unknown>>('/api/v1/me/mfa/passkeys/options')
      const credential = await createPasskey(options)
      return http.post<{ recoveryCodes?: string[] }>('/api/v1/me/mfa/passkeys', {
        label: label.trim(),
        credential,
      })
    },
    refresh,
    done: 'Passkey added',
    onDone: ({ recoveryCodes }) => onDone(recoveryCodes),
    quiet: true,
  })
  return (
    <Dialog
      title="Add a passkey"
      description="Your browser asks you to confirm with this device or a security key."
      onClose={onClose}
    >
      <form
        className="grid gap-4"
        onSubmit={(event) => {
          event.preventDefault()
          add.mutate()
        }}
      >
        {add.error && (
          <Notice tone="danger" text={passkeyProblem(add.error) ?? messageOf(add.error)} />
        )}
        <TextField
          label="Name"
          hint="Helps you tell your passkeys apart later."
          placeholder="Work laptop"
          required
          maxLength={64}
          value={label}
          onChange={(event) => setLabel(event.target.value)}
        />
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="primary" busy={add.isPending}>
            Continue
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  )
}

function RecoveryCodesDialog({ codes, onClose }: { codes: string[]; onClose: () => void }) {
  return (
    <Dialog
      title="Save your recovery codes"
      description="Each code signs you in once if you lose your other factors. They are shown only now, and earlier codes no longer work."
      onClose={onClose}
    >
      <CodeBlock label="Recovery codes" code={codes.join('\n')} />
      <DialogActions>
        <Button variant="primary" onClick={onClose}>
          I have saved them
        </Button>
      </DialogActions>
    </Dialog>
  )
}

const passwordSchema = z.object({
  currentPassword: z.string().min(1, 'Enter your current password'),
  newPassword,
})
type PasswordInput = z.infer<typeof passwordSchema>

function PasswordPanel() {
  const client = useQueryClient()
  const { user } = useSession()
  const form = useForm<PasswordInput>({
    resolver: zodResolver(passwordSchema),
    defaultValues: { currentPassword: '', newPassword: '' },
  })
  const { errors } = form.formState
  const change = useAction({
    run: (input: PasswordInput) => http.post('/api/v1/me/password', input),
    refresh: [['me']],
    done: 'Password changed. Your other sessions were signed out.',
    onDone: () => {
      form.reset()
      void client.invalidateQueries({ queryKey: sessionQuery.queryKey })
    },
    quiet: true,
  })
  return (
    <Panel title="Password">
      <form
        noValidate
        className="grid max-w-lg gap-4"
        onSubmit={form.handleSubmit((input) =>
          change.mutate(input, { onError: (error) => showProblem(error, form) }),
        )}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        {/* Lets password managers update the right entry. */}
        <input type="text" autoComplete="username" value={user.email} readOnly hidden />
        <PasswordField
          label="Current password"
          autoComplete="current-password"
          error={errors.currentPassword?.message}
          {...form.register('currentPassword')}
        />
        <PasswordField
          label="New password"
          autoComplete="new-password"
          hint={PASSWORD_HINT}
          error={errors.newPassword?.message}
          {...form.register('newPassword')}
        />
        <Button
          type="submit"
          variant="primary"
          className="justify-self-start"
          busy={change.isPending}
        >
          Change password
        </Button>
      </form>
    </Panel>
  )
}
