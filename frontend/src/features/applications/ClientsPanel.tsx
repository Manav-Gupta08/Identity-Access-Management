import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery } from '@tanstack/react-query'
import { KeySquare, Plus } from 'lucide-react'
import { useState } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { z } from 'zod'
import { Status, Tag } from '@/components/Badge'
import { Button } from '@/components/Button'
import { Copyable } from '@/components/Copy'
import { ConfirmDialog, Dialog, DialogActions } from '@/components/Dialog'
import { EmptyState, ErrorState, Notice, Spinner } from '@/components/Feedback'
import { CheckField, SelectField, TextField } from '@/components/Field'
import { ListInput } from '@/components/ListInput'
import { Facts, Panel } from '@/components/Panel'
import { Time } from '@/components/Time'
import { useAction } from '@/hooks/useAction'
import { useCan } from '@/hooks/useSession'
import { humanize, minutes } from '@/services/format'
import { http } from '@/services/http'
import { messageOf, showProblem } from '@/services/problems'
import { queries } from '@/services/queries'
import type { Application, ClientSettings, IssuedClient, OAuthClient } from '@/services/types'

export function ClientsPanel({ application }: { application: Application }) {
  const can = useCan()
  const manage = can('applications.manage')
  const clients = useQuery(queries.clients(application.id))
  const [editing, setEditing] = useState<OAuthClient | 'new'>()
  const [issued, setIssued] = useState<IssuedClient>()
  if (clients.isPending) return <Spinner />
  if (clients.isError) {
    return <ErrorState error={clients.error} retry={() => void clients.refetch()} />
  }
  return (
    <div className="grid gap-6">
      {clients.data.length === 0 ? (
        <Panel flush>
          <EmptyState
            icon={KeySquare}
            title="No OAuth clients yet"
            action={
              manage && (
                <Button variant="primary" icon={Plus} onClick={() => setEditing('new')}>
                  Create client
                </Button>
              )
            }
          >
            A client is the identity this application uses with the authorization server. Most
            applications have one for each environment.
          </EmptyState>
        </Panel>
      ) : (
        <>
          {manage && (
            <div className="flex justify-end">
              <Button icon={Plus} onClick={() => setEditing('new')}>
                Create client
              </Button>
            </div>
          )}
          {clients.data.map((client) => (
            <ClientCard
              key={client.id}
              application={application}
              client={client}
              manage={manage && client.status === 'ACTIVE'}
              onEdit={() => setEditing(client)}
              onIssued={setIssued}
            />
          ))}
        </>
      )}
      {editing && (
        <ClientDialog
          application={application}
          {...(editing !== 'new' && { client: editing })}
          onClose={() => setEditing(undefined)}
          onIssued={setIssued}
        />
      )}
      {issued?.clientSecret && (
        <SecretDialog
          client={issued.client}
          secret={issued.clientSecret}
          onClose={() => setIssued(undefined)}
        />
      )}
    </div>
  )
}

function UriList({ values }: { values: string[] }) {
  if (values.length === 0) return <span className="text-muted">None</span>
  return (
    <ul className="grid gap-1">
      {values.map((value) => (
        <li key={value} className="font-mono text-[13px] break-all">
          {value}
        </li>
      ))}
    </ul>
  )
}

function ClientCard({
  application,
  client,
  manage,
  onEdit,
  onIssued,
}: {
  application: Application
  client: OAuthClient
  manage: boolean
  onEdit: () => void
  onIssued: (issued: IssuedClient) => void
}) {
  const [confirming, setConfirming] = useState<'rotate' | 'revoke'>()
  const url = `/api/v1/applications/${application.id}/clients/${client.id}`
  const refresh = [['applications']]
  const rotate = useAction({
    run: () => http.post<IssuedClient>(`${url}/secret`),
    refresh,
    onDone: (result) => {
      setConfirming(undefined)
      onIssued(result)
    },
    quiet: true,
  })
  const revoke = useAction({
    run: () => http.delete(url),
    refresh,
    done: `${client.name} revoked`,
    onDone: () => setConfirming(undefined),
    quiet: true,
  })
  const people = application.type !== 'MACHINE'
  return (
    <Panel
      title={client.name}
      description={
        <Status tone={client.status === 'ACTIVE' ? 'success' : 'neutral'}>
          {humanize(client.status)}
        </Status>
      }
      actions={
        manage && (
          <>
            <Button size="sm" onClick={onEdit}>
              Edit
            </Button>
            {client.type === 'CONFIDENTIAL' && (
              <Button size="sm" onClick={() => setConfirming('rotate')}>
                Replace secret
              </Button>
            )}
            <Button size="sm" onClick={() => setConfirming('revoke')}>
              Revoke
            </Button>
          </>
        )
      }
    >
      <Facts
        items={[
          ['Client ID', <Copyable key="id" value={client.clientId} label="client ID" />],
          [
            'Secret',
            client.type === 'PUBLIC' ? (
              'None. This client proves itself with PKCE.'
            ) : (
              <span key="secret">
                <span className="font-mono text-[13px]">••••{client.secretHint}</span>
                {client.secretRotatedAt && (
                  <span className="text-muted">
                    , replaced <Time at={client.secretRotatedAt} />
                  </span>
                )}
              </span>
            ),
          ],
          [
            'Grants',
            <span key="grants" className="flex flex-wrap gap-1">
              {client.grantTypes.map((grant) => (
                <Tag key={grant} mono>
                  {grant}
                </Tag>
              ))}
            </span>,
          ],
          [
            'Scopes',
            <span key="scopes" className="flex flex-wrap gap-1">
              {client.scopes.map((scope) => (
                <Tag key={scope} mono>
                  {scope}
                </Tag>
              ))}
            </span>,
          ],
          ...(people
            ? ([
                ['Redirect addresses', <UriList key="uris" values={client.redirectUris} />],
                ['After sign-out', <UriList key="logout" values={client.postLogoutRedirectUris} />],
                ['Consent', client.requireConsent ? 'Members are asked once' : 'Not asked'],
              ] as [string, React.ReactNode][])
            : []),
          ['Access tokens last', minutes(Math.round(client.accessTokenTtlSeconds / 60))],
          ['Last used', <Time key="used" at={client.lastUsedAt} />],
        ]}
      />
      {confirming === 'rotate' && (
        <ConfirmDialog
          title="Replace the client secret?"
          action="Replace secret"
          danger
          busy={rotate.isPending}
          error={rotate.error ? messageOf(rotate.error) : undefined}
          onConfirm={() => rotate.mutate()}
          onClose={() => setConfirming(undefined)}
        >
          <p>
            The current secret stops working immediately. Have access to the configuration of{' '}
            {application.name} ready so you can enter the new one.
          </p>
        </ConfirmDialog>
      )}
      {confirming === 'revoke' && (
        <ConfirmDialog
          title={`Revoke ${client.name}?`}
          action="Revoke client"
          danger
          busy={revoke.isPending}
          error={revoke.error ? messageOf(revoke.error) : undefined}
          onConfirm={() => revoke.mutate()}
          onClose={() => setConfirming(undefined)}
        >
          <p>
            Its tokens end now and it can never be used again. To restore access later, create a new
            client.
          </p>
        </ConfirmDialog>
      )}
    </Panel>
  )
}

function SecretDialog({
  client,
  secret,
  onClose,
}: {
  client: OAuthClient
  secret: string
  onClose: () => void
}) {
  return (
    <Dialog title="Save the client secret" onClose={onClose}>
      <Notice
        tone="warning"
        text="This is the only time the secret is shown. Store it in the application's secret manager, not in its source code."
      />
      <div className="mt-5">
        <Facts
          items={[
            ['Client ID', <Copyable key="id" value={client.clientId} label="client ID" />],
            ['Client secret', <Copyable key="secret" value={secret} label="client secret" />],
          ]}
        />
      </div>
      <DialogActions>
        <Button variant="primary" onClick={onClose}>
          I have saved it
        </Button>
      </DialogActions>
    </Dialog>
  )
}

const uri = (value: string) => {
  if (value.includes('*')) return 'Wildcards are not allowed. Enter each address in full.'
  try {
    return new URL(value).hash ? 'Leave out the part after #' : undefined
  } catch {
    return 'Enter a complete address such as https://app.example.com/callback'
  }
}

const settingsSchema = (people: boolean) =>
  z.object({
    name: z.string().trim().min(1, 'Enter a name').max(120, 'Use at most 120 characters'),
    authMethod: z.enum(['client_secret_basic', 'client_secret_post', 'none']),
    scopes: z.array(z.string()).max(100, 'Use at most 100 scopes'),
    redirectUris: people
      ? z.array(z.string()).min(1, 'Add at least one address').max(20, 'Use at most 20 addresses')
      : z.array(z.string()),
    postLogoutRedirectUris: z.array(z.string()).max(20, 'Use at most 20 addresses'),
    requireConsent: z.boolean(),
    accessTokenMinutes: z
      .number({ error: 'Enter a number' })
      .int('Enter whole minutes')
      .min(1, 'At least 1 minute')
      .max(60, 'At most 60 minutes'),
    refreshTokenDays: z
      .number({ error: 'Enter a number' })
      .int('Enter whole days')
      .min(1, 'At least 1 day')
      .max(30, 'At most 30 days'),
  })
type SettingsInput = z.infer<ReturnType<typeof settingsSchema>>

function ClientDialog({
  application,
  client,
  onClose,
  onIssued,
}: {
  application: Application
  client?: OAuthClient
  onClose: () => void
  onIssued: (issued: IssuedClient) => void
}) {
  const people = application.type !== 'MACHINE'
  const confidential = application.type === 'WEB' || application.type === 'MACHINE'
  const form = useForm<SettingsInput>({
    resolver: zodResolver(settingsSchema(people)),
    defaultValues: {
      name: client?.name ?? application.name,
      authMethod: client?.authMethod ?? (confidential ? 'client_secret_basic' : 'none'),
      scopes: client?.scopes ?? (people ? ['openid', 'profile', 'email'] : []),
      redirectUris: client?.redirectUris ?? [],
      postLogoutRedirectUris: client?.postLogoutRedirectUris ?? [],
      requireConsent: client?.requireConsent ?? false,
      accessTokenMinutes: client ? Math.round(client.accessTokenTtlSeconds / 60) : 15,
      refreshTokenDays: client ? Math.round(client.refreshTokenTtlSeconds / 86_400) || 1 : 14,
    },
  })
  const { errors } = form.formState
  const url = `/api/v1/applications/${application.id}/clients`
  const save = useAction({
    run: async (settings: ClientSettings): Promise<IssuedClient> =>
      client
        ? {
            client: await http.put<OAuthClient>(`${url}/${client.id}`, {
              settings,
              version: client.version,
            }),
          }
        : http.post<IssuedClient>(url, settings),
    refresh: [['applications']],
    done: client ? 'Client saved' : 'Client created',
    onDone: (result) => {
      onClose()
      onIssued(result)
    },
    quiet: true,
  })
  return (
    <Dialog title={client ? `Edit ${client.name}` : 'Create OAuth client'} onClose={onClose} wide>
      <form
        noValidate
        className="grid gap-5"
        onSubmit={form.handleSubmit(({ accessTokenMinutes, refreshTokenDays, ...input }) =>
          save.mutate(
            {
              ...input,
              accessTokenTtlSeconds: accessTokenMinutes * 60,
              refreshTokenTtlSeconds: refreshTokenDays * 86_400,
            },
            { onError: (error) => showProblem(error, form) },
          ),
        )}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField
            label="Name"
            autoComplete="off"
            error={errors.name?.message}
            {...form.register('name')}
          />
          {confidential && (
            <SelectField label="How it sends its secret" {...form.register('authMethod')}>
              <option value="client_secret_basic">Authorization header</option>
              <option value="client_secret_post">Request body</option>
            </SelectField>
          )}
        </div>
        {people && (
          <>
            <Controller
              control={form.control}
              name="redirectUris"
              render={({ field }) => (
                <ListInput
                  label="Redirect addresses"
                  hint="Where people return after signing in. Compared character by character."
                  placeholder="https://app.example.com/callback"
                  mono
                  check={uri}
                  value={field.value}
                  onChange={field.onChange}
                  error={errors.redirectUris?.message}
                />
              )}
            />
            <Controller
              control={form.control}
              name="postLogoutRedirectUris"
              render={({ field }) => (
                <ListInput
                  label="Addresses after sign-out (optional)"
                  placeholder="https://app.example.com/"
                  mono
                  check={uri}
                  value={field.value}
                  onChange={field.onChange}
                  error={errors.postLogoutRedirectUris?.message}
                />
              )}
            />
          </>
        )}
        <Controller
          control={form.control}
          name="scopes"
          render={({ field }) => (
            <ListInput
              label="Scopes"
              hint={
                people
                  ? application.type === 'WEB'
                    ? 'offline_access lets it stay connected with refresh tokens.'
                    : 'What the client may ask for.'
                  : 'What the service may ask for: scopes your organization allows, or management permissions such as users.read.'
              }
              mono
              value={field.value}
              onChange={field.onChange}
              error={errors.scopes?.message}
            />
          )}
        />
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField
            label="Access token lifetime in minutes"
            type="number"
            inputMode="numeric"
            error={errors.accessTokenMinutes?.message}
            {...form.register('accessTokenMinutes', { valueAsNumber: true })}
          />
          {application.type === 'WEB' && (
            <TextField
              label="Refresh token lifetime in days"
              type="number"
              inputMode="numeric"
              error={errors.refreshTokenDays?.message}
              {...form.register('refreshTokenDays', { valueAsNumber: true })}
            />
          )}
        </div>
        {people && (
          <CheckField
            label="Ask members for consent"
            hint="For applications run by someone else. Members see what is shared and agree once."
            {...form.register('requireConsent')}
          />
        )}
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="primary" busy={save.isPending}>
            {client ? 'Save client' : 'Create client'}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  )
}
