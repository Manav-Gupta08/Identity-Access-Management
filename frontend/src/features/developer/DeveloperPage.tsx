import { useQuery } from '@tanstack/react-query'
import { ChevronRight, KeySquare } from 'lucide-react'
import { useMemo, useState } from 'react'
import { Link, useParams } from 'react-router'
import { Tag } from '@/components/Badge'
import { ButtonLink } from '@/components/Button'
import { CodeBlock, Copyable } from '@/components/Copy'
import { EmptyState, ErrorState, Notice, Spinner } from '@/components/Feedback'
import { FilterBar, FilterSelect } from '@/components/FilterBar'
import { Facts, PageHeader, Panel } from '@/components/Panel'
import { Search } from '@/components/Search'
import { Tabs } from '@/components/Tabs'
import { typeNames } from '@/features/applications/labels'
import { useFilters } from '@/hooks/useFilters'
import { useCan } from '@/hooks/useSession'
import { count, plural } from '@/services/format'
import { http } from '@/services/http'
import { queries } from '@/services/queries'
import { describeScope } from '@/services/scopes'
import type { ApplicationType, ProviderMetadata } from '@/services/types'
import { NotFoundPage } from '@/layouts/StatusPages'
import {
  type OpenApiDocument,
  type Operation,
  operationsByResource,
  type Property,
} from './openapi'
import { guide } from './snippets'

const sections = {
  guide: { label: 'Integration guide', Section: GuideSection },
  clients: { label: 'Clients', Section: ClientsSection },
  discovery: { label: 'Discovery', Section: DiscoverySection },
  api: { label: 'API reference', Section: ApiSection },
}

export function DeveloperPage() {
  const { section = 'guide' } = useParams()
  if (!Object.hasOwn(sections, section)) return <NotFoundPage />
  const { Section } = sections[section as keyof typeof sections]
  return (
    <>
      <PageHeader
        title="Developers"
        description="Connect an application with OpenID Connect, or automate administration through the API."
      />
      <Tabs
        label="Developers"
        items={Object.entries(sections).map(([key, { label }]) => ({
          to: key === 'guide' ? '/developers' : `/developers/${key}`,
          label,
        }))}
      />
      <Section />
    </>
  )
}

function GuideSection() {
  const can = useCan()
  const { get, set } = useFilters()
  const provider = useQuery(queries.provider)
  const allowed = can('applications.read')
  const applications = useQuery({ ...queries.applications({ size: 100 }), enabled: allowed })
  const application = applications.data?.items.find((entry) => entry.id === get('application'))
  const clients = useQuery({
    ...queries.clients(application?.id ?? ''),
    enabled: application !== undefined,
  })
  const active = clients.data?.filter((client) => client.status === 'ACTIVE') ?? []
  const client = active.find((entry) => entry.id === get('client')) ?? active[0]
  const chosenType = get('type')
  const type: ApplicationType =
    application?.type ??
    (Object.hasOwn(typeNames, chosenType) ? (chosenType as ApplicationType) : 'WEB')

  if (provider.isError) return <ErrorState error={provider.error} />
  if (!provider.data) return <Spinner />

  const people = type !== 'MACHINE'
  const context = {
    issuer: provider.data.issuer,
    secretInBody: client?.authMethod === 'client_secret_post',
    clientId: client?.clientId ?? 'YOUR_CLIENT_ID',
    redirectUri: client?.redirectUris[0] ?? 'https://app.example.com/callback',
    scopes: client?.scopes.join(' ') || (people ? 'openid profile email' : 'users.read'),
    audience: application?.audience ?? client?.clientId ?? 'YOUR_CLIENT_ID',
  }
  return (
    <div className="grid gap-6">
      <Panel
        title="Your application"
        description="The examples below use the values of the client you choose."
      >
        <div className="flex flex-wrap items-center gap-2">
          {allowed && (
            <FilterSelect
              label="Application"
              all="Example values"
              value={application?.id ?? ''}
              onChange={(value) => set({ application: value, client: undefined })}
              options={(applications.data?.items ?? []).map((entry) => [entry.id, entry.name])}
            />
          )}
          {application ? (
            active.length > 1 && (
              <FilterSelect
                label="Client"
                value={client?.id ?? ''}
                onChange={(value) => set({ client: value })}
                options={active.map((entry) => [entry.id, entry.name])}
              />
            )
          ) : (
            <FilterSelect
              label="Kind of application"
              value={type}
              onChange={(value) => set({ type: value })}
              options={Object.entries(typeNames).map(([key, { name }]) => [key, name])}
            />
          )}
        </div>
        {application && clients.isSuccess && !client && (
          <Notice
            tone="info"
            className="mt-4"
            text={
              <>
                {application.name} has no active client yet.{' '}
                <Link
                  to={`/applications/${application.id}/clients`}
                  className="font-medium text-primary-text hover:underline"
                >
                  Create one
                </Link>{' '}
                to see its values here.
              </>
            }
          />
        )}
        <p className="mt-4 text-muted">{typeNames[type].text}</p>
      </Panel>

      <Panel
        title="1. Configure it"
        description="Libraries that support discovery find everything else from the issuer."
      >
        <Facts
          items={[
            ['Issuer', <Copyable key="issuer" value={context.issuer} label="issuer" />],
            ['Client ID', <Copyable key="client" value={context.clientId} label="client ID" />],
            [
              'Client secret',
              type === 'WEB' || type === 'MACHINE'
                ? 'Shown once when the client is created. Keep it in a secret manager.'
                : 'None',
            ],
            ...(people
              ? ([
                  [
                    'Redirect address',
                    <Copyable key="uri" value={context.redirectUri} label="redirect address" />,
                  ],
                  ['PKCE', 'Required for every client, with S256'],
                ] as [string, React.ReactNode][])
              : []),
            [
              'Scopes',
              <span key="scopes" className="flex flex-wrap gap-1">
                {context.scopes.split(' ').map((scope) => (
                  <Tag key={scope} mono>
                    {scope}
                  </Tag>
                ))}
              </span>,
            ],
          ]}
        />
      </Panel>

      {guide(type, context).map((step, index) => (
        <Panel key={step.title} title={`${index + 2}. ${step.title}`} description={step.text}>
          <CodeBlock label={step.label} code={step.code} />
        </Panel>
      ))}
    </div>
  )
}

function ClientsSection() {
  const can = useCan()
  const allowed = can('applications.read')
  const applications = useQuery({ ...queries.applications({ size: 100 }), enabled: allowed })
  if (!allowed) {
    return (
      <Panel flush>
        <EmptyState icon={KeySquare} title="Clients are managed by administrators">
          Ask someone who manages applications in your organization to register yours.
        </EmptyState>
      </Panel>
    )
  }
  if (applications.isError) {
    return <ErrorState error={applications.error} retry={() => void applications.refetch()} />
  }
  if (!applications.data) return <Spinner />
  if (applications.data.items.length === 0) {
    return (
      <Panel flush>
        <EmptyState
          icon={KeySquare}
          title="No applications yet"
          action={
            can('applications.create') && (
              <ButtonLink to="/applications?new" variant="primary">
                Register application
              </ButtonLink>
            )
          }
        >
          Register an application first. Its clients then appear here.
        </EmptyState>
      </Panel>
    )
  }
  return (
    <Panel
      title="Applications and their clients"
      flush
      actions={
        can('applications.create') && (
          <ButtonLink to="/applications?new" size="sm">
            Register application
          </ButtonLink>
        )
      }
    >
      <ul className="divide-y divide-line border-t border-line">
        {applications.data.items.map((application) => (
          <li key={application.id}>
            <Link
              to={`/applications/${application.id}/clients`}
              className="flex items-center gap-4 px-5 py-3.5 transition-colors hover:bg-elevated focus-visible:outline-offset-[-2px]"
            >
              <span className="min-w-0 flex-1">
                <span className="block truncate font-medium">{application.name}</span>
                <span className="block text-[13px] text-muted">
                  {typeNames[application.type].name}
                </span>
              </span>
              <span className="text-muted">{plural(application.clientCount, 'client')}</span>
              <ChevronRight className="size-4 text-muted" aria-hidden />
            </Link>
          </li>
        ))}
      </ul>
    </Panel>
  )
}

const endpoints: [keyof ProviderMetadata & string, string][] = [
  ['authorization_endpoint', 'Authorization'],
  ['token_endpoint', 'Token'],
  ['userinfo_endpoint', 'User info'],
  ['jwks_uri', 'Signing keys'],
  ['end_session_endpoint', 'Sign-out'],
  ['revocation_endpoint', 'Revocation'],
  ['introspection_endpoint', 'Introspection'],
]

function DiscoverySection() {
  const provider = useQuery(queries.provider)
  if (provider.isError) {
    return <ErrorState error={provider.error} retry={() => void provider.refetch()} />
  }
  if (!provider.data) return <Spinner />
  const metadata = provider.data
  return (
    <div className="grid gap-6">
      <Panel
        title="Endpoints"
        description={
          <>
            Published at{' '}
            <Copyable
              value={`${metadata.issuer}/.well-known/openid-configuration`}
              label="discovery address"
            />
          </>
        }
      >
        <Facts
          items={endpoints
            .filter(([key]) => typeof metadata[key] === 'string')
            .map(([key, label]) => [
              label,
              <Copyable key={key} value={metadata[key] as string} label={label.toLowerCase()} />,
            ])}
        />
      </Panel>
      <Panel title="Scopes">
        <Facts
          items={(metadata.scopes_supported ?? []).map((scope) => [scope, describeScope(scope)])}
        />
      </Panel>
      <CodeBlock label="Full document" code={JSON.stringify(metadata, null, 2)} />
    </div>
  )
}

function ApiSection() {
  const [search, setSearch] = useState('')
  const document = useQuery({
    queryKey: ['openapi'],
    queryFn: () => http.get<OpenApiDocument>('/api/v1/openapi'),
    staleTime: Infinity,
  })
  const groups = useMemo(
    () => (document.data ? operationsByResource(document.data) : []),
    [document.data],
  )
  if (document.isError) {
    return <ErrorState error={document.error} retry={() => void document.refetch()} />
  }
  if (!document.data) return <Spinner />
  const wanted = search.toLowerCase()
  const shown = groups
    .map(
      ([resource, operations]) =>
        [
          resource,
          operations.filter(({ path, title, method, access }) =>
            `${method} ${path} ${title} ${access}`.toLowerCase().includes(wanted),
          ),
        ] as const,
    )
    .filter(([, operations]) => operations.length > 0)
  return (
    <div className="grid gap-6">
      <Notice
        tone="info"
        text={
          <>
            Services call this API with an access token from the client credentials grant, whose
            scopes include the permission shown beside the operation. Operations marked “Person
            only” need a recent identity confirmation, so they refuse service tokens. Errors are
            problem documents (RFC 9457) with a stable <code className="font-mono">code</code>.
          </>
        }
      />
      <Panel flush>
        <FilterBar>
          <Search label="Search operations" value={search} onChange={setSearch} />
          <span className="text-[13px] text-muted">
            {count(shown.reduce((sum, [, operations]) => sum + operations.length, 0))} operations
          </span>
        </FilterBar>
        {shown.length === 0 && <EmptyState icon={KeySquare} title="No operation matches" />}
        {shown.map(([resource, operations]) => (
          <section key={resource} aria-label={resource} className="border-t border-line">
            <h2 className="px-5 pt-4 pb-1 font-mono text-[13px] font-semibold">{resource}</h2>
            <ul className="pb-2">
              {operations.map((operation) => (
                <li key={operation.id}>
                  <OperationRow operation={operation} />
                </li>
              ))}
            </ul>
          </section>
        ))}
      </Panel>
    </div>
  )
}

const accessNames: Record<string, string> = { self: 'Own account', public: 'Public' }

function OperationRow({ operation }: { operation: Operation }) {
  return (
    <details className="group">
      <summary className="flex list-none items-center gap-3 px-5 py-2 hover:bg-elevated focus-visible:outline-offset-[-2px]">
        <ChevronRight
          className="size-3.5 shrink-0 text-muted transition-transform group-open:rotate-90"
          aria-hidden
        />
        <span className="w-14 shrink-0 font-mono text-xs font-semibold text-primary-text">
          {operation.method}
        </span>
        <code className="min-w-0 flex-1 truncate font-mono text-[13px]">{operation.path}</code>
        <span className="hidden items-center gap-1.5 sm:flex">
          {operation.stepUp && <Tag>Person only</Tag>}
          <Tag mono={operation.access.includes('.')}>
            {accessNames[operation.access] ?? operation.access}
          </Tag>
        </span>
      </summary>
      <div className="grid gap-4 px-5 pt-1 pb-5 sm:pl-13">
        <p className="text-muted">{operation.title}</p>
        <PropertyTable
          title="Parameters"
          rows={operation.parameters.map((row) => ({ ...row, note: row.place }))}
        />
        <PropertyTable title="Request body" rows={operation.body} />
        <PropertyTable
          title={`Response ${operation.status}${operation.responseType ? ` · ${operation.responseType}` : ''}`}
          rows={operation.response}
          empty="No content"
        />
      </div>
    </details>
  )
}

function PropertyTable({
  title,
  rows,
  empty,
}: {
  title: string
  rows: (Property & { note?: string })[]
  empty?: string
}) {
  if (rows.length === 0 && !empty) return null
  return (
    <div className="min-w-0 overflow-x-auto">
      <p className="mb-1.5 text-xs font-medium text-muted">{title}</p>
      {rows.length === 0 ? (
        <p className="text-[13px] text-muted">{empty}</p>
      ) : (
        <table className="w-full text-left text-[13px]" aria-label={title}>
          <tbody>
            {rows.map((row) => (
              <tr key={row.name} className="border-t border-line">
                <td className="w-1/3 py-1.5 pr-4 font-mono">{row.name}</td>
                <td className="py-1.5 pr-4 text-muted">{row.type}</td>
                <td className="py-1.5 text-right text-muted">
                  {[row.note, row.required && 'required'].filter(Boolean).join(', ')}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  )
}
