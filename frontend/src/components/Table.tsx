import { clsx } from 'clsx'
import { ChevronLeft, ChevronRight } from 'lucide-react'
import type { ReactNode } from 'react'
import { IconButton } from './Button'
import { ErrorState, Skeleton } from './Feedback'

export interface Column<T> {
  header: string
  cell: (row: T) => ReactNode
  /** Hides less important columns on narrow screens. */
  className?: string
  /** Keeps the header for screen readers only, for columns of buttons. */
  quiet?: boolean
}

interface TableProps<T> {
  label: string
  columns: Column<T>[]
  rows: T[] | undefined
  rowKey: (row: T) => string
  empty: ReactNode
  error?: unknown
  retry?: () => void
  /** Dims the previous rows while the next ones load, instead of flashing a placeholder. */
  stale?: boolean
}

export function Table<T>({
  label,
  columns,
  rows,
  rowKey,
  empty,
  error,
  retry,
  stale = false,
}: TableProps<T>) {
  if (error && !rows) return <ErrorState error={error} {...(retry && { retry })} />
  if (rows?.length === 0) return <>{empty}</>
  return (
    // Positioned, so visually hidden text is clipped here instead of widening the page.
    <div className="relative overflow-x-auto">
      <table
        aria-label={label}
        aria-busy={!rows || stale}
        className={clsx(
          'w-full border-collapse text-left transition-opacity',
          stale && 'opacity-60',
        )}
      >
        <thead>
          <tr className="border-b border-line">
            {columns.map((column) => (
              <th
                key={column.header}
                scope="col"
                className={clsx(
                  'px-5 py-2.5 text-xs font-medium whitespace-nowrap text-muted',
                  column.className,
                )}
              >
                {column.quiet ? <span className="sr-only">{column.header}</span> : column.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows
            ? rows.map((row) => (
                <tr
                  key={rowKey(row)}
                  className="border-b border-line transition-colors last:border-0 hover:bg-elevated"
                >
                  {columns.map((column) => (
                    <td
                      key={column.header}
                      className={clsx('px-5 py-3 align-middle', column.className)}
                    >
                      {column.cell(row)}
                    </td>
                  ))}
                </tr>
              ))
            : Array.from({ length: 5 }, (_, index) => (
                <tr key={index} className="border-b border-line last:border-0">
                  {columns.map((column) => (
                    <td key={column.header} className={clsx('px-5 py-4', column.className)}>
                      <Skeleton className="h-3.5 w-3/4" />
                    </td>
                  ))}
                </tr>
              ))}
        </tbody>
      </table>
    </div>
  )
}

export function Pagination({
  page,
  size,
  total,
  onPage,
}: {
  page: number
  size: number
  total: number
  onPage: (page: number) => void
}) {
  if (total <= size && page === 0) return null
  const first = Math.min(page * size + 1, total)
  const last = Math.min((page + 1) * size, total)
  return (
    <nav
      aria-label="Pages"
      className="flex items-center justify-between gap-4 border-t border-line px-5 py-2.5 text-[13px] text-muted"
    >
      <span className="tabular-nums">
        {first}–{last} of {total}
      </span>
      <span className="flex gap-1">
        <IconButton
          icon={ChevronLeft}
          label="Previous page"
          disabled={page === 0}
          onClick={() => onPage(page - 1)}
        />
        <IconButton
          icon={ChevronRight}
          label="Next page"
          disabled={last >= total}
          onClick={() => onPage(page + 1)}
        />
      </span>
    </nav>
  )
}
