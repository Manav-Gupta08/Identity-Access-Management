import { count } from '@/services/format'
import type { Share } from '@/services/types'

/** Ranked amounts as thin bars. Every value is printed, so nothing depends on hovering. */
export function BarList({
  items,
  label,
  empty,
  format = (name) => name,
}: {
  items: Share[]
  label: string
  empty: string
  format?: (label: string) => string
}) {
  if (items.length === 0) return <p className="py-4 text-muted">{empty}</p>
  const highest = Math.max(...items.map((item) => item.count))
  return (
    <ul aria-label={label} className="grid gap-3">
      {items.map((item) => (
        <li key={item.label}>
          <div className="mb-1 flex justify-between gap-4 text-[13px]">
            <span className="min-w-0 truncate">{format(item.label)}</span>
            <span className="font-medium tabular-nums">{count(item.count)}</span>
          </div>
          <div className="h-1.5" aria-hidden>
            <div
              className="h-full min-w-0.5 rounded-r-full bg-primary"
              style={{ width: `${(item.count / highest) * 100}%` }}
            />
          </div>
        </li>
      ))}
    </ul>
  )
}
