import { useInfiniteQuery } from '@tanstack/react-query'
import { Download, FileSearch } from 'lucide-react'
import { useState } from 'react'
import { Status } from '@/components/Badge'
import { Button } from '@/components/Button'
import { CodeBlock, Copyable } from '@/components/Copy'
import { Dialog } from '@/components/Dialog'
import { severityTone } from '@/components/EventList'
import { EmptyState } from '@/components/Feedback'
import { FilterBar, FilterSelect } from '@/components/FilterBar'
import { Menu } from '@/components/Menu'
import { Facts, Panel } from '@/components/Panel'
import { Search } from '@/components/Search'
import { Table } from '@/components/Table'
import { Moment, Time } from '@/components/Time'
import { useAction } from '@/hooks/useAction'
import { useFilters } from '@/hooks/useFilters'
import { usePeriod } from '@/hooks/usePeriod'
import { useCan } from '@/hooks/useSession'
import { humanize } from '@/services/format'
import { http } from '@/services/http'
import { queries } from '@/services/queries'
import type { AuditEvent } from '@/services/types'
import { SecurityHeader } from './SecurityTabs'

const categories = [
  'ACCESS',
  'APPLICATION',
  'CREDENTIAL',
  'IDENTITY',
  'ORGANIZATION',
  'POLICY',
  'SECURITY',
  'SESSION',
]

export function AuditPage() {
  const can = useCan()
  const { get, set } = useFilters()
  const period = usePeriod(get('period'))
  const [open, setOpen] = useState<AuditEvent>()
  const filter = {
    search: get('search'),
    category: get('category'),
    severity: get('severity'),
    result: get('result'),
    from: period.from,
  }
  const events = useInfiniteQuery(queries.auditEvents({ ...filter, limit: 50 }))
  const download = useAction({
    run: (format: 'CSV' | 'JSON') =>
      http.download(
        '/api/v1/audit-events/export',
        { ...filter, format },
        `audit-events.${format.toLowerCase()}`,
      ),
    done: 'Export downloaded',
  })
  const rows = events.data?.pages.flatMap((page) => page.items)
  return (
    <>
      <SecurityHeader
        actions={
          can('audit.export') && (
            <Menu
              trigger={(props) => (
                <Button icon={Download} busy={download.isPending} {...props}>
                  Export
                </Button>
              )}
              header={
                <p className="max-w-52 text-xs text-muted">
                  Contains every event that matches the filters.
                </p>
              }
              items={[
                { label: 'Spreadsheet (CSV)', onSelect: () => download.mutate('CSV') },
                { label: 'JSON', onSelect: () => download.mutate('JSON') },
              ]}
            />
          )
        }
      />
      <Panel flush>
        <FilterBar>
          <FilterSelect
            label="Period"
            value={period.value}
            onChange={(value) => set({ period: value })}
            options={period.options}
          />
          <Search
            label="Search people and targets"
            value={filter.search}
            onChange={(search) => set({ search })}
          />
          <FilterSelect
            label="Category"
            all="Any category"
            value={filter.category}
            onChange={(category) => set({ category })}
            options={categories.map((category) => [category, humanize(category)])}
          />
          <FilterSelect
            label="Severity"
            all="Any severity"
            value={filter.severity}
            onChange={(severity) => set({ severity })}
            options={['INFO', 'WARNING', 'CRITICAL'].map((key) => [key, humanize(key)])}
          />
          <FilterSelect
            label="Result"
            all="Any result"
            value={filter.result}
            onChange={(result) => set({ result })}
            options={[
              ['SUCCESS', 'Succeeded'],
              ['FAILURE', 'Failed'],
            ]}
          />
        </FilterBar>
        <Table
          label="Audit events"
          rows={rows}
          rowKey={(event) => event.id}
          error={events.error}
          retry={() => void events.refetch()}
          stale={events.isPlaceholderData}
          columns={[
            {
              header: 'Event',
              cell: (event) => (
                <button
                  type="button"
                  className="text-left font-medium underline-offset-4 hover:underline"
                  onClick={() => setOpen(event)}
                >
                  <Status tone={severityTone[event.severity]}>{humanize(event.type)}</Status>
                </button>
              ),
            },
            {
              header: 'By',
              className: 'hidden sm:table-cell',
              cell: (event) => (
                <span className="block max-w-56 truncate">
                  {event.actor ?? humanize(event.actorType)}
                </span>
              ),
            },
            {
              header: 'Target',
              className: 'hidden md:table-cell',
              cell: (event) => (
                <span className="block max-w-64 truncate">{event.target ?? '–'}</span>
              ),
            },
            {
              header: 'Address',
              className: 'hidden xl:table-cell',
              cell: (event) => (
                <span className="font-mono text-[13px]">{event.ipAddress ?? '–'}</span>
              ),
            },
            { header: 'When', cell: (event) => <Time at={event.occurredAt} /> },
          ]}
          empty={
            <EmptyState icon={FileSearch} title="No events match">
              Try a longer period or clear a filter.
            </EmptyState>
          }
        />
        {events.hasNextPage && (
          <div className="border-t border-line p-3 text-center">
            <Button
              size="sm"
              variant="ghost"
              busy={events.isFetchingNextPage}
              onClick={() => void events.fetchNextPage()}
            >
              Show older events
            </Button>
          </div>
        )}
      </Panel>
      {open && <EventDialog event={open} onClose={() => setOpen(undefined)} />}
    </>
  )
}

function EventDialog({ event, onClose }: { event: AuditEvent; onClose: () => void }) {
  const details = event.metadata && Object.keys(event.metadata).length > 0
  return (
    <Dialog title={humanize(event.type)} onClose={onClose} wide>
      <Facts
        items={[
          ['When', <Moment key="when" at={event.occurredAt} />],
          ['Result', event.result === 'SUCCESS' ? 'Succeeded' : 'Failed'],
          [
            'Severity',
            <Status key="severity" tone={severityTone[event.severity]}>
              {humanize(event.severity)}
            </Status>,
          ],
          ['Category', humanize(event.category)],
          ['By', event.actor ?? humanize(event.actorType)],
          ['Target', event.target],
          ['Address', event.ipAddress],
          ['Browser', event.userAgent],
          [
            'Correlation ID',
            event.correlationId && (
              <Copyable key="correlation" value={event.correlationId} label="correlation ID" />
            ),
          ],
        ]}
      />
      {details && (
        <CodeBlock
          className="mt-5"
          label="Details"
          code={JSON.stringify(event.metadata, null, 2)}
        />
      )}
    </Dialog>
  )
}
