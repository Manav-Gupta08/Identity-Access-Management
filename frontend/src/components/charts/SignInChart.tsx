import { useLayoutEffect, useMemo, useRef, useState } from 'react'
import { count } from '@/services/format'
import type { SignInBucket } from '@/services/types'
import { niceScale } from './scale'

const HEIGHT = 200
const TOP = 12
const BOTTOM = 26
const LEFT = 36
const PLOT = HEIGHT - TOP - BOTTOM
const HOUR = 3_600_000

const series = [
  { key: 'succeeded', label: 'Succeeded', fill: 'var(--primary)' },
  { key: 'failed', label: 'Failed', fill: 'var(--danger)' },
] as const

/** A column with rounded top corners and a square foot, so its height reads from the baseline. */
function column(x: number, y: number, width: number, height: number, rounded: boolean) {
  const radius = rounded ? Math.min(4, width / 2, height) : 0
  return `M${x} ${y + height}V${y + radius}q0 ${-radius} ${radius} ${-radius}h${width - 2 * radius}q${radius} 0 ${radius} ${radius}V${y + height}z`
}

function useWidth() {
  const ref = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(0)
  useLayoutEffect(() => {
    const element = ref.current
    if (!element) return
    const observer = new ResizeObserver(([entry]) => entry && setWidth(entry.contentRect.width))
    observer.observe(element)
    return () => observer.disconnect()
  }, [])
  return [ref, width] as const
}

/** Sign-ins over time, stacked by outcome, with the same numbers available as a table. */
export function SignInChart({
  buckets,
  stale = false,
}: {
  buckets: SignInBucket[]
  stale?: boolean
}) {
  const [ref, width] = useWidth()
  const [active, setActive] = useState<number>()
  const [table, setTable] = useState(false)

  const step =
    buckets.length > 1
      ? new Date(buckets[1]!.start).getTime() - new Date(buckets[0]!.start).getTime()
      : 24 * HOUR
  const { axisLabel, rangeLabel } = useMemo(() => {
    const axis = new Intl.DateTimeFormat(
      undefined,
      step < 6 * HOUR
        ? { hour: 'numeric' }
        : step < 24 * HOUR
          ? { weekday: 'short' }
          : { day: 'numeric', month: 'short' },
    )
    const range = new Intl.DateTimeFormat(
      undefined,
      step >= 24 * HOUR ? { dateStyle: 'medium' } : { dateStyle: 'medium', timeStyle: 'short' },
    )
    return {
      axisLabel: (at: string) => axis.format(new Date(at)),
      rangeLabel: (at: string) =>
        step >= 24 * HOUR
          ? range.format(new Date(at))
          : range.formatRange(new Date(at), new Date(new Date(at).getTime() + step)),
    }
  }, [step])

  const { ticks, max } = niceScale(Math.max(0, ...buckets.map((b) => b.succeeded + b.failed)))
  const plotWidth = Math.max(0, width - LEFT)
  const band = plotWidth / Math.max(1, buckets.length)
  const thickness = Math.min(24, Math.max(2, band - 2))
  const y = (value: number) => TOP + PLOT * (1 - value / max)

  // Labels start where the text changes, so four buckets of one day share one date.
  const starts = buckets
    .map((bucket, index) => ({ index, text: axisLabel(bucket.start) }))
    .filter(({ text }, position, all) => position === 0 || all[position - 1]!.text !== text)
  const every = Math.ceil((starts.length * 58) / Math.max(1, plotWidth))
  const labels = starts.filter((_, position) => position % every === 0)
  const shown = active === undefined ? undefined : buckets[active]

  return (
    <div className={stale ? 'opacity-60 transition-opacity' : 'transition-opacity'}>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <ul className="flex gap-4 text-[13px] text-muted">
          {series.map(({ key, label, fill }) => (
            <li key={key} className="flex items-center gap-1.5">
              <svg className="size-2.5" aria-hidden>
                <rect width="10" height="10" rx="2" fill={fill} />
              </svg>
              {label}
            </li>
          ))}
        </ul>
        <button
          type="button"
          className="text-[13px] font-medium text-primary-text hover:underline"
          aria-pressed={table}
          onClick={() => setTable(!table)}
        >
          {table ? 'Show chart' : 'Show table'}
        </button>
      </div>
      {table ? (
        // Scrollable with the keyboard as well.
        // oxlint-disable-next-line jsx-a11y/no-noninteractive-tabindex
        <div className="max-h-56 overflow-y-auto" tabIndex={0}>
          <table className="w-full text-left text-[13px]" aria-label="Sign-ins over time">
            <thead className="sticky top-0 bg-surface text-muted">
              <tr>
                <th className="py-1.5 font-medium">Period</th>
                <th className="py-1.5 text-right font-medium">Succeeded</th>
                <th className="py-1.5 text-right font-medium">Failed</th>
              </tr>
            </thead>
            <tbody className="tabular-nums">
              {buckets.toReversed().map((bucket) => (
                <tr key={bucket.start} className="border-t border-line">
                  <td className="py-1.5">{rangeLabel(bucket.start)}</td>
                  <td className="py-1.5 text-right">{count(bucket.succeeded)}</td>
                  <td className="py-1.5 text-right">{count(bucket.failed)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <div ref={ref} className="relative" style={{ height: HEIGHT }}>
          {width > 0 && (
            <svg
              width={width}
              height={HEIGHT}
              role="group"
              aria-label="Sign-ins over time. Use the arrow keys to read each period."
              onPointerLeave={() => setActive(undefined)}
            >
              {ticks.map((tick) => (
                <g key={tick}>
                  <line
                    x1={LEFT}
                    x2={width}
                    y1={y(tick)}
                    y2={y(tick)}
                    stroke="var(--line)"
                    shapeRendering="crispEdges"
                  />
                  <text
                    x={LEFT - 8}
                    y={y(tick) + 4}
                    textAnchor="end"
                    className="fill-muted text-[11px] tabular-nums"
                  >
                    {count(tick)}
                  </text>
                </g>
              ))}
              {labels.map(({ index, text }) => (
                <text
                  key={index}
                  x={LEFT + band * index}
                  y={HEIGHT - 6}
                  className="fill-muted text-[11px]"
                >
                  {text}
                </text>
              ))}
              {buckets.map((bucket, index) => {
                const x = LEFT + band * index + (band - thickness) / 2
                const base = y(0)
                const good = base - y(bucket.succeeded)
                const bad = base - y(bucket.failed)
                // Two pixels of surface keep the stacked parts apart without an outline.
                const gap = good > 0 && bad > 0 ? 2 : 0
                return (
                  <g
                    key={bucket.start}
                    opacity={active === undefined || active === index ? 1 : 0.45}
                  >
                    {good > 0 && (
                      <path
                        d={column(x, base - good, thickness, good, bad === 0)}
                        fill={series[0].fill}
                      />
                    )}
                    {bad > 0 && (
                      <path
                        d={column(x, base - good - bad, thickness, Math.max(1, bad - gap), true)}
                        fill={series[1].fill}
                      />
                    )}
                    <rect
                      x={LEFT + band * index}
                      y={TOP}
                      width={band}
                      height={PLOT}
                      fill="transparent"
                      role="img"
                      // One stop for the whole chart; the arrow keys move between periods.
                      tabIndex={index === (active ?? buckets.length - 1) ? 0 : -1}
                      aria-label={`${rangeLabel(bucket.start)}: ${bucket.succeeded} succeeded, ${bucket.failed} failed`}
                      className="outline-none"
                      onPointerMove={() => setActive(index)}
                      onFocus={() => setActive(index)}
                      onBlur={() => setActive(undefined)}
                      onKeyDown={(event) => {
                        const move = { ArrowLeft: -1, ArrowRight: 1 }[event.key]
                        if (!move) return
                        event.preventDefault()
                        const all = event.currentTarget.ownerSVGElement?.querySelectorAll('rect')
                        all?.[index + move]?.focus()
                      }}
                    />
                  </g>
                )
              })}
            </svg>
          )}
          {shown && active !== undefined && (
            <div
              className="pointer-events-none absolute top-0 z-10 w-max rounded-md border border-line bg-elevated px-3 py-2 text-[13px] shadow-float"
              style={{
                left: LEFT + band * (active + 0.5),
                transform: `translateX(${active > buckets.length / 2 ? 'calc(-100% - 14px)' : '14px'})`,
              }}
            >
              <p className="mb-1 text-xs text-muted">{rangeLabel(shown.start)}</p>
              {series.map(({ key, label, fill }) => (
                <p key={key} className="flex items-center gap-2">
                  <svg className="h-0.5 w-3" aria-hidden>
                    <rect width="12" height="2" fill={fill} />
                  </svg>
                  <strong className="font-semibold">{count(shown[key])}</strong>
                  <span className="text-muted">{label.toLowerCase()}</span>
                </p>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  )
}
