import { useQuery } from '@tanstack/react-query'
import { CircleCheck, CircleX, Plus, ScrollText } from 'lucide-react'
import { useState } from 'react'
import { Status, Tag } from '@/components/Badge'
import { Button } from '@/components/Button'
import { ConfirmDialog } from '@/components/Dialog'
import { EmptyState, Notice } from '@/components/Feedback'
import { CheckField, Field, SelectField, TextField } from '@/components/Field'
import { PageHeader, Panel } from '@/components/Panel'
import { Search } from '@/components/Search'
import { Table } from '@/components/Table'
import { Tabs } from '@/components/Tabs'
import { methodNames } from '@/features/applications/labels'
import { useAction } from '@/hooks/useAction'
import { useCan } from '@/hooks/useSession'
import { humanize } from '@/services/format'
import { http } from '@/services/http'
import { messageOf } from '@/services/problems'
import { queries } from '@/services/queries'
import type { AccessOutcome, AccessPolicy, AuthMethod, Member } from '@/services/types'
import { describe } from './conditions'
import { PolicyDialog } from './PolicyDialog'

function Header({ onCreate }: { onCreate?: (() => void) | undefined }) {
  return (
    <>
      <PageHeader
        title="Access policies"
        description="Rules about who, where and when, checked on top of roles. A matching deny rule always wins."
        actions={
          onCreate && (
            <Button icon={Plus} variant="primary" onClick={onCreate}>
              Create policy
            </Button>
          )
        }
      />
      <Tabs
        label="Access policies"
        items={[
          { to: '/policies', label: 'Policies' },
          { to: '/policies/test', label: 'Test access' },
        ]}
      />
    </>
  )
}

export function PoliciesPage() {
  const can = useCan()
  const manage = can('policies.manage')
  const policies = useQuery(queries.policies)
  const [editing, setEditing] = useState<AccessPolicy | 'new'>()
  const [deleting, setDeleting] = useState<AccessPolicy>()
  const remove = useAction({
    run: (policy: AccessPolicy) => http.delete(`/api/v1/access-policies/${policy.id}`),
    refresh: [['policies']],
    done: 'Policy deleted',
    onDone: () => setDeleting(undefined),
    quiet: true,
  })
  return (
    <>
      <Header onCreate={manage ? () => setEditing('new') : undefined} />
      <Panel flush>
        <Table
          label="Access policies"
          rows={policies.data}
          rowKey={(policy) => policy.id}
          error={policies.error}
          retry={() => void policies.refetch()}
          columns={[
            {
              header: 'Policy',
              cell: (policy) => (
                <span className="block max-w-xl">
                  <span className="flex flex-wrap items-center gap-2 font-medium">
                    {policy.name}
                    {!policy.enabled && <Tag>Off</Tag>}
                  </span>
                  <span className="mt-0.5 block text-[13px] text-muted">
                    When {describe(policy.conditions)}
                  </span>
                </span>
              ),
            },
            {
              header: 'Effect',
              cell: (policy) =>
                policy.effect === 'ALLOW' ? (
                  <Status tone="success">Allow</Status>
                ) : (
                  <Status tone="danger">Deny</Status>
                ),
            },
            {
              header: 'Applies to',
              className: 'hidden md:table-cell',
              cell: (policy) =>
                policy.applicationName ??
                (policy.actions.includes('application.access') ? 'All applications' : 'Management'),
            },
            {
              header: 'Actions',
              quiet: true,
              cell: (policy) =>
                manage && (
                  <span className="flex justify-end gap-1">
                    <Button size="sm" variant="ghost" onClick={() => setEditing(policy)}>
                      Edit
                    </Button>
                    <Button size="sm" variant="ghost" onClick={() => setDeleting(policy)}>
                      Delete
                    </Button>
                  </span>
                ),
            },
          ]}
          empty={
            <EmptyState icon={ScrollText} title="No access policies">
              Without policies, roles and application settings alone decide who gets in. Add one to
              limit access by network, time, department or sign-in strength.
            </EmptyState>
          }
        />
      </Panel>
      {editing && (
        <PolicyDialog
          {...(editing !== 'new' && { policy: editing })}
          onClose={() => setEditing(undefined)}
        />
      )}
      {deleting && (
        <ConfirmDialog
          title={`Delete ${deleting.name}?`}
          action="Delete policy"
          danger
          busy={remove.isPending}
          error={remove.error ? messageOf(remove.error) : undefined}
          onConfirm={() => remove.mutate(deleting)}
          onClose={() => setDeleting(undefined)}
        >
          <p>
            {deleting.effect === 'DENY'
              ? 'People it kept out may get access again.'
              : 'If it was the last allow policy for an application, everyone else with access can sign in again.'}
          </p>
        </ConfirmDialog>
      )}
    </>
  )
}

const checkNames: Record<string, string> = {
  organization_active: 'The organization is active',
  account_active: 'The account is active',
  membership_active: 'The membership is active',
  application_enabled: 'The application is enabled',
  role_assigned: 'The member is assigned to the application, if it needs that',
  assurance_level: 'The sign-in is strong enough',
  authentication_method: 'The application accepts the sign-in method',
  no_allow_policy_matched: 'No allow policy matched',
}

function describeCheck(name: string): string {
  if (name.startsWith('deny:')) return `Deny policy “${name.slice(5)}” does not apply`
  if (name.startsWith('allow:')) return `Allow policy “${name.slice(6)}” matches`
  return checkNames[name] ?? humanize(name)
}

/** Runs the real decision for a member and an application, without anyone having to sign in. */
export function PolicyTestPage() {
  const can = useCan()
  const [member, setMember] = useState<Member>()
  const [search, setSearch] = useState('')
  const [applicationId, setApplicationId] = useState('')
  const [methods, setMethods] = useState<AuthMethod[]>(['PASSWORD'])
  const [ipAddress, setIpAddress] = useState('')
  const people = useQuery({
    ...queries.members({ search, size: 6 }),
    enabled: can('users.read') && search !== '',
  })
  const applications = useQuery({
    ...queries.applications({ size: 100 }),
    enabled: can('applications.read'),
  })
  const strong = methods.includes('PASSKEY') || methods.length > 1
  const test = useAction({
    run: () =>
      http.post<AccessOutcome>('/api/v1/access-policies/evaluate', {
        userId: member?.id,
        applicationId,
        assuranceLevel: strong ? 2 : 1,
        authMethods: methods,
        ipAddress: ipAddress.trim() || undefined,
      }),
    quiet: true,
  })

  if (!can('users.read') || !can('applications.read')) {
    return (
      <>
        <Header />
        <Notice
          tone="info"
          text="Testing access needs permission to view members and applications."
        />
      </>
    )
  }
  return (
    <>
      <Header />
      <div className="grid items-start gap-6 lg:grid-cols-2">
        <Panel
          title="Situation"
          description="Nothing is changed or recorded as a sign-in. The current policies are used."
        >
          <form
            className="grid gap-4"
            onSubmit={(event) => {
              event.preventDefault()
              test.mutate()
            }}
          >
            {member ? (
              <Field label="Member">
                {(control) => (
                  <div className="flex items-center gap-2">
                    <input
                      {...control}
                      className="control"
                      readOnly
                      value={`${member.displayName} (${member.email})`}
                    />
                    <Button onClick={() => setMember(undefined)}>Change</Button>
                  </div>
                )}
              </Field>
            ) : (
              <div className="grid gap-1.5">
                <p className="text-[13px] font-medium">Member</p>
                <Search
                  label="Search members"
                  value={search}
                  onChange={setSearch}
                  className="w-full"
                />
                {search !== '' && people.data && (
                  <ul className="rounded-md border border-line p-1">
                    {people.data.items.length === 0 && (
                      <li className="px-3 py-2 text-muted">No one matches</li>
                    )}
                    {people.data.items.map((option) => (
                      <li key={option.id}>
                        <button
                          type="button"
                          className="w-full rounded px-3 py-1.5 text-left hover:bg-hover"
                          onClick={() => {
                            setMember(option)
                            test.reset()
                          }}
                        >
                          {option.displayName}{' '}
                          <span className="text-[13px] text-muted">{option.email}</span>
                        </button>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            )}
            <SelectField
              label="Application"
              required
              value={applicationId}
              onChange={(event) => {
                setApplicationId(event.target.value)
                test.reset()
              }}
            >
              <option value="" disabled>
                Choose an application
              </option>
              {applications.data?.items.map((application) => (
                <option key={application.id} value={application.id}>
                  {application.name}
                </option>
              ))}
            </SelectField>
            <fieldset className="grid gap-2">
              <legend className="mb-1.5 text-[13px] font-medium">Signed in with</legend>
              <div className="grid gap-2 sm:grid-cols-2">
                {(['PASSWORD', 'TOTP', 'PASSKEY'] as const).map((method) => (
                  <CheckField
                    key={method}
                    label={methodNames[method]}
                    checked={methods.includes(method)}
                    onChange={(event) => {
                      setMethods(
                        event.target.checked
                          ? [...methods, method]
                          : methods.filter((other) => other !== method),
                      )
                      test.reset()
                    }}
                  />
                ))}
              </div>
            </fieldset>
            <TextField
              label="IP address (optional)"
              hint="Your own address is used when this is empty."
              placeholder="203.0.113.10"
              value={ipAddress}
              onChange={(event) => {
                setIpAddress(event.target.value)
                test.reset()
              }}
            />
            <Button
              type="submit"
              variant="primary"
              className="justify-self-start"
              busy={test.isPending}
              disabled={!member || !applicationId || methods.length === 0}
            >
              Test access
            </Button>
          </form>
        </Panel>
        <Panel title="Decision">
          <div aria-live="polite">
            {test.error && <Notice tone="danger" text={messageOf(test.error)} />}
            {!test.data && !test.error && (
              <p className="text-muted">
                Choose a member and an application to see each step of the decision.
              </p>
            )}
            {test.data && (
              <>
                <Notice
                  tone={test.data.allowed ? 'success' : 'warning'}
                  title={test.data.allowed ? 'Access allowed' : 'Access denied'}
                  text={
                    test.data.decidingPolicy &&
                    `Decided by: ${checkNames[test.data.decidingPolicy] ?? test.data.decidingPolicy}`
                  }
                />
                <ol className="mt-4 grid gap-2">
                  {test.data.checks.map((check) => (
                    <li key={check.name} className="flex items-start gap-2.5">
                      {check.passed ? (
                        <CircleCheck
                          className="mt-0.5 size-4 shrink-0 text-success"
                          aria-label="Yes"
                        />
                      ) : (
                        <CircleX
                          className="mt-0.5 size-4 shrink-0 text-danger-text"
                          aria-label="No"
                        />
                      )}
                      {describeCheck(check.name)}
                    </li>
                  ))}
                </ol>
              </>
            )}
          </div>
        </Panel>
      </div>
    </>
  )
}
