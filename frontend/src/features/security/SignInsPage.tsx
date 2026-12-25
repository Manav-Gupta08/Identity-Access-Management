import { useInfiniteQuery } from '@tanstack/react-query'
import { Button } from '@/components/Button'
import { FilterBar, FilterSelect } from '@/components/FilterBar'
import { Panel } from '@/components/Panel'
import { Search } from '@/components/Search'
import { SignInTable } from '@/components/SignInTable'
import { useFilters } from '@/hooks/useFilters'
import { usePeriod } from '@/hooks/usePeriod'
import { useCan } from '@/hooks/useSession'
import { queries } from '@/services/queries'
import { SecurityHeader } from './SecurityTabs'

export function SignInsPage() {
  const can = useCan()
  const { get, set } = useFilters()
  const period = usePeriod(get('period'))
  const search = get('search')
  const result = get('result')
  const events = useInfiniteQuery(queries.signIns({ search, result, from: period.from, limit: 50 }))
  return (
    <>
      <SecurityHeader />
      <Panel flush>
        <FilterBar>
          <FilterSelect
            label="Period"
            value={period.value}
            onChange={(value) => set({ period: value })}
            options={period.options}
          />
          <Search
            label="Search people or addresses"
            value={search}
            onChange={(value) => set({ search: value })}
          />
          <FilterSelect
            label="Result"
            all="Any result"
            value={result}
            onChange={(value) => set({ result: value })}
            options={[
              ['SUCCESS', 'Succeeded'],
              ['FAILURE', 'Failed'],
            ]}
          />
        </FilterBar>
        <SignInTable
          rows={events.data?.pages.flatMap((page) => page.items)}
          error={events.error}
          retry={() => void events.refetch()}
          stale={events.isPlaceholderData}
          people
          linked={can('users.read')}
        />
        {events.hasNextPage && (
          <div className="border-t border-line p-3 text-center">
            <Button
              size="sm"
              variant="ghost"
              busy={events.isFetchingNextPage}
              onClick={() => void events.fetchNextPage()}
            >
              Show older sign-ins
            </Button>
          </div>
        )}
      </Panel>
    </>
  )
}
