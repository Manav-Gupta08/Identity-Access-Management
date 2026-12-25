import { useQuery } from '@tanstack/react-query'
import { ExternalLink } from 'lucide-react'
import { useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import { Button } from '@/components/Button'
import { ConfirmDialog } from '@/components/Dialog'
import { ErrorState, Spinner } from '@/components/Feedback'
import { Facts, PageHeader, Panel } from '@/components/Panel'
import { Tabs } from '@/components/Tabs'
import { Time } from '@/components/Time'
import { RoleManager } from '@/features/roles/RoleManager'
import { useAction } from '@/hooks/useAction'
import { useCan } from '@/hooks/useSession'
import { count } from '@/services/format'
import { http } from '@/services/http'
import { messageOf } from '@/services/problems'
import { queries } from '@/services/queries'
import type { Application, ApplicationSettings } from '@/services/types'
import { NotFoundPage } from '@/layouts/StatusPages'
import { ApplicationForm } from './ApplicationForm'
import { ApplicationStatus } from './ApplicationsPage'
import { ClientsPanel } from './ClientsPanel'
import { methodNames, typeNames } from './labels'
import { PermissionsPanel } from './PermissionsPanel'

const back = { to: '/applications', label: 'Applications' }

export function ApplicationPage() {
  const { id = '', section = 'overview' } = useParams()
  const can = useCan()
  const { data: application, error, refetch } = useQuery(queries.application(id))
  if (error) {
    return (
      <>
        <PageHeader title="Application" back={back} />
        <ErrorState error={error} retry={() => void refetch()} />
      </>
    )
  }
  if (!application) return <Spinner />

  const base = `/applications/${id}`
  const tabs = [
    { to: base, label: 'Overview' },
    { to: `${base}/clients`, label: 'OAuth clients' },
    ...(can('roles.read')
      ? [
          { to: `${base}/permissions`, label: 'Permissions' },
          { to: `${base}/roles`, label: 'Roles' },
        ]
      : []),
    ...(can('applications.manage') ? [{ to: `${base}/settings`, label: 'Settings' }] : []),
  ]
  if (section !== 'overview' && !tabs.some((tab) => tab.to === `${base}/${section}`)) {
    return <NotFoundPage />
  }
  return (
    <>
      <PageHeader
        title={application.name}
        description={
          <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
            {typeNames[application.type].name}
            <ApplicationStatus status={application.status} />
          </span>
        }
        back={back}
        actions={
          application.launchUrl && (
            <a
              href={application.launchUrl}
              target="_blank"
              rel="noreferrer"
              className="inline-flex h-9 items-center gap-2 rounded-md border border-line bg-elevated px-3.5 font-medium hover:bg-hover"
            >
              <ExternalLink className="size-4" aria-hidden />
              Open
            </a>
          )
        }
      />
      <Tabs label={application.name} items={tabs} />
      {section === 'overview' && <Overview application={application} />}
      {section === 'clients' && <ClientsPanel application={application} />}
      {section === 'permissions' && <PermissionsPanel applicationId={id} />}
      {section === 'roles' && <RoleManager applicationId={id} />}
      {section === 'settings' && (
        <SettingsSection key={application.version} application={application} />
      )}
    </>
  )
}

function Overview({ application }: { application: Application }) {
  return (
    <Panel title="Details">
      <Facts
        items={[
          ['Description', application.description],
          ['Start address', application.launchUrl],
          ['API audience', application.audience ?? 'Client ID'],
          [
            'Access',
            application.type === 'MACHINE'
              ? 'Uses its own credentials'
              : application.assignmentRequired
                ? `Only assigned members (${count(application.assignedMemberCount)})`
                : 'Every active member',
          ],
          [
            'Sign-in strength',
            application.requiredAssuranceLevel === 2
              ? 'Two factors or a passkey'
              : 'Any accepted sign-in',
          ],
          [
            'Accepted methods',
            application.allowedAuthMethods.length === 0
              ? 'All'
              : application.allowedAuthMethods.map((method) => methodNames[method]).join(', '),
          ],
          ['OAuth clients', count(application.clientCount)],
          ['Registered', <Time key="registered" at={application.createdAt} />],
        ]}
      />
    </Panel>
  )
}

function SettingsSection({ application }: { application: Application }) {
  const navigate = useNavigate()
  const [confirming, setConfirming] = useState<'disable' | 'delete'>()
  const url = `/api/v1/applications/${application.id}`
  const refresh = [['applications'], ['dashboard']]
  const save = useAction({
    run: (settings: ApplicationSettings) =>
      http.put<Application>(url, { settings, version: application.version }),
    refresh,
    done: 'Settings saved',
    quiet: true,
  })
  const enable = useAction({
    run: () => http.post(`${url}/enable`),
    refresh,
    done: 'Application enabled',
  })
  const disable = useAction({
    run: () => http.post(`${url}/disable`),
    refresh,
    done: 'Application disabled',
    onDone: () => setConfirming(undefined),
    quiet: true,
  })
  const remove = useAction({
    run: () => http.delete(url),
    refresh: [['applications', 'list'], ['dashboard'], ['policies']],
    done: `${application.name} deleted`,
    onDone: () => void navigate('/applications'),
    quiet: true,
  })
  return (
    <div className="grid gap-6">
      <Panel title="Settings">
        <ApplicationForm
          type={application.type}
          initial={application}
          action="Save settings"
          busy={save.isPending}
          onSubmit={(settings, onError) => save.mutate(settings, { onError })}
        />
      </Panel>
      <Panel title="Availability">
        <ul className="divide-y divide-line">
          <li className="flex flex-wrap items-center justify-between gap-4 pb-4">
            <div className="min-w-0 flex-1 basis-64">
              <p className="font-medium">
                {application.status === 'ACTIVE' ? 'Disable' : 'Enable'} the application
              </p>
              <p className="text-[13px] text-muted">
                {application.status === 'ACTIVE'
                  ? 'Stops sign-ins and ends the tokens issued to it. You can enable it again.'
                  : 'Lets its clients sign people in and request tokens again.'}
              </p>
            </div>
            {application.status === 'ACTIVE' ? (
              <Button onClick={() => setConfirming('disable')}>Disable</Button>
            ) : (
              <Button busy={enable.isPending} onClick={() => enable.mutate()}>
                Enable
              </Button>
            )}
          </li>
          <li className="flex flex-wrap items-center justify-between gap-4 pt-4">
            <div className="min-w-0 flex-1 basis-64">
              <p className="font-medium">Delete the application</p>
              <p className="text-[13px] text-muted">
                Removes its clients, permissions, roles and policies for good.
              </p>
            </div>
            <Button variant="danger" onClick={() => setConfirming('delete')}>
              Delete
            </Button>
          </li>
        </ul>
      </Panel>
      {confirming === 'disable' && (
        <ConfirmDialog
          title={`Disable ${application.name}?`}
          action="Disable application"
          danger
          busy={disable.isPending}
          error={disable.error ? messageOf(disable.error) : undefined}
          onConfirm={() => disable.mutate()}
          onClose={() => setConfirming(undefined)}
        >
          <p>Nobody can sign in to it, and tokens it already holds are revoked.</p>
        </ConfirmDialog>
      )}
      {confirming === 'delete' && (
        <ConfirmDialog
          title={`Delete ${application.name}?`}
          action="Delete application"
          danger
          busy={remove.isPending}
          error={remove.error ? messageOf(remove.error) : undefined}
          onConfirm={() => remove.mutate()}
          onClose={() => setConfirming(undefined)}
        >
          <p>
            This cannot be undone. Its clients, permissions, roles and the policies that apply only
            to it are removed as well. Audit events are kept.
          </p>
        </ConfirmDialog>
      )}
    </div>
  )
}
