import { useQuery } from '@tanstack/react-query'
import { clsx } from 'clsx'
import { AppWindow, Bot, Globe, type LucideIcon, Plus, Server, Smartphone } from 'lucide-react'
import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { Status } from '@/components/Badge'
import { Button } from '@/components/Button'
import { Dialog } from '@/components/Dialog'
import { EmptyState } from '@/components/Feedback'
import { FilterBar, FilterSelect } from '@/components/FilterBar'
import { PageHeader, Panel } from '@/components/Panel'
import { Search } from '@/components/Search'
import { Pagination, Table } from '@/components/Table'
import { Time } from '@/components/Time'
import { useAction } from '@/hooks/useAction'
import { useFilters } from '@/hooks/useFilters'
import { useCan } from '@/hooks/useSession'
import { count } from '@/services/format'
import { http } from '@/services/http'
import { queries } from '@/services/queries'
import type { Application, ApplicationSettings, ApplicationType } from '@/services/types'
import { ApplicationForm } from './ApplicationForm'
import { typeNames } from './labels'

const SIZE = 25

const typeIcons: Record<ApplicationType, LucideIcon> = {
  WEB: Server,
  SPA: Globe,
  NATIVE: Smartphone,
  MACHINE: Bot,
}

export function ApplicationsPage() {
  const can = useCan()
  const { get, set, page, has } = useFilters()
  const search = get('search')
  const status = get('status')
  const applications = useQuery(queries.applications({ search, status, page, size: SIZE }))
  return (
    <>
      <PageHeader
        title="Applications"
        description="Software that signs people in through this service or calls APIs with its tokens."
        actions={
          can('applications.create') && (
            <Button icon={Plus} variant="primary" onClick={() => set({ new: '1' })}>
              Register application
            </Button>
          )
        }
      />
      <Panel flush>
        <FilterBar>
          <Search
            label="Search applications"
            value={search}
            onChange={(value) => set({ search: value })}
          />
          <FilterSelect
            label="Status"
            all="Any status"
            value={status}
            onChange={(value) => set({ status: value })}
            options={[
              ['ACTIVE', 'Enabled'],
              ['DISABLED', 'Disabled'],
            ]}
          />
        </FilterBar>
        <Table
          label="Applications"
          rows={applications.data?.items}
          rowKey={(application) => application.id}
          error={applications.error}
          retry={() => void applications.refetch()}
          stale={applications.isPlaceholderData}
          columns={[
            {
              header: 'Name',
              cell: (application) => {
                const Icon = typeIcons[application.type]
                return (
                  <span className="flex min-w-0 items-center gap-3">
                    <Icon className="size-4.5 shrink-0 text-muted" aria-hidden />
                    <span className="min-w-0">
                      <Link
                        to={`/applications/${application.id}`}
                        className="block truncate font-medium underline-offset-4 hover:underline"
                      >
                        {application.name}
                      </Link>
                      <span className="block truncate text-[13px] text-muted">
                        {typeNames[application.type].name}
                      </span>
                    </span>
                  </span>
                )
              },
            },
            {
              header: 'Status',
              cell: (application) => <ApplicationStatus status={application.status} />,
            },
            {
              header: 'Clients',
              className: 'hidden text-right tabular-nums sm:table-cell',
              cell: (application) => count(application.clientCount),
            },
            {
              header: 'Assigned',
              className: 'hidden text-right tabular-nums md:table-cell',
              cell: (application) => count(application.assignedMemberCount),
            },
            {
              header: 'Changed',
              className: 'hidden lg:table-cell',
              cell: (application) => <Time at={application.updatedAt} />,
            },
          ]}
          empty={
            <EmptyState
              icon={AppWindow}
              title={search || status ? 'No application matches' : 'No applications yet'}
            >
              {search || status
                ? 'Try another search or clear the filter.'
                : 'Register the first one to let members sign in to it.'}
            </EmptyState>
          }
        />
        {applications.data && (
          <Pagination
            page={page}
            size={SIZE}
            total={applications.data.total}
            onPage={(next) => set({ page: next })}
          />
        )}
      </Panel>
      {has('new') && can('applications.create') && (
        <RegisterDialog onClose={() => set({ new: undefined })} />
      )}
    </>
  )
}

export function ApplicationStatus({ status }: { status: Application['status'] }) {
  return status === 'ACTIVE' ? (
    <Status tone="success">Enabled</Status>
  ) : (
    <Status tone="neutral">Disabled</Status>
  )
}

function RegisterDialog({ onClose }: { onClose: () => void }) {
  const [type, setType] = useState<ApplicationType>()
  const navigate = useNavigate()
  const register = useAction({
    run: (settings: ApplicationSettings) =>
      http.post<Application>('/api/v1/applications', { type, settings }),
    refresh: [['applications'], ['dashboard']],
    done: (application) => `${application.name} registered`,
    onDone: (application) => void navigate(`/applications/${application.id}/clients`),
    quiet: true,
  })
  return (
    <Dialog
      title="Register application"
      description={
        type
          ? typeNames[type].text
          : 'What kind of application is it? This cannot be changed later.'
      }
      onClose={onClose}
    >
      {type ? (
        <ApplicationForm
          type={type}
          action="Register"
          busy={register.isPending}
          onSubmit={(settings, onError) => register.mutate(settings, { onError })}
          onCancel={() => setType(undefined)}
        />
      ) : (
        <ul className="grid gap-2">
          {(Object.keys(typeNames) as ApplicationType[]).map((option) => {
            const Icon = typeIcons[option]
            return (
              <li key={option}>
                <button
                  type="button"
                  className={clsx(
                    'flex w-full items-start gap-3 rounded-md border border-line px-4 py-3 text-left transition-colors',
                    'hover:border-edge hover:bg-elevated',
                  )}
                  onClick={() => setType(option)}
                >
                  <Icon className="mt-0.5 size-4.5 shrink-0 text-primary-text" aria-hidden />
                  <span>
                    <span className="block font-medium">{typeNames[option].name}</span>
                    <span className="block text-[13px] text-muted">{typeNames[option].text}</span>
                  </span>
                </button>
              </li>
            )
          })}
        </ul>
      )}
    </Dialog>
  )
}
