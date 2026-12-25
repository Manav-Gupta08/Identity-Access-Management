import type { ReactNode } from 'react'
import { Link } from 'react-router'

/** Headline numbers in one shared frame, separated by hairlines rather than separate cards. */
export function StatRow({ children }: { children: ReactNode }) {
  return (
    <dl className="grid grid-cols-2 gap-px overflow-hidden rounded-lg border border-line bg-line lg:grid-cols-4">
      {children}
    </dl>
  )
}

export function StatTile({
  label,
  value,
  detail,
  to,
}: {
  label: string
  value: ReactNode
  detail?: ReactNode
  /** Where the number comes from, for people who may look at it. */
  to?: string | false
}) {
  return (
    <div className="relative bg-surface px-5 py-4">
      <dt className="text-[13px] text-muted">
        {to ? (
          <Link to={to} className="after:absolute after:inset-0 hover:text-text">
            {label}
          </Link>
        ) : (
          label
        )}
      </dt>
      <dd className="mt-1 text-2xl font-semibold tracking-tight">{value}</dd>
      {detail && <dd className="mt-0.5 text-[13px] text-muted">{detail}</dd>}
    </div>
  )
}

/** A share of a whole. The track is a lighter step of the fill's own hue. */
export function Meter({ label, value, total }: { label: string; value: number; total: number }) {
  const percent = total === 0 ? 0 : Math.round((value / total) * 100)
  return (
    <div
      role="meter"
      aria-label={label}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={percent}
      className="h-1.5 overflow-hidden rounded-full bg-primary/20"
    >
      <div className="h-full rounded-full bg-primary" style={{ width: `${percent}%` }} />
    </div>
  )
}
