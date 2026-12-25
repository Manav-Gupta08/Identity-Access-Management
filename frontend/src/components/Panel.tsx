import { clsx } from 'clsx'
import { ChevronLeft } from 'lucide-react'
import { type ReactNode, useEffect, useId } from 'react'
import { Link } from 'react-router'

export function PageHeader({
  title,
  description,
  actions,
  back,
}: {
  title: string
  description?: ReactNode
  actions?: ReactNode
  back?: { to: string; label: string }
}) {
  useEffect(() => {
    document.title = `${title} · Identity and Access Management`
  }, [title])
  return (
    <header className="mb-6">
      {back && (
        <Link
          to={back.to}
          className="mb-2 -ml-1 inline-flex items-center gap-1 text-[13px] text-muted hover:text-text"
        >
          <ChevronLeft className="size-4" aria-hidden />
          {back.label}
        </Link>
      )}
      <div className="flex flex-wrap items-start gap-x-6 gap-y-3">
        <div className="min-w-0 flex-1 basis-64">
          <h1 className="text-xl font-semibold tracking-tight text-balance break-words">{title}</h1>
          {description && (
            <div className="mt-1 max-w-2xl text-pretty text-muted">{description}</div>
          )}
        </div>
        {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
      </div>
    </header>
  )
}

export function Panel({
  title,
  description,
  actions,
  children,
  flush = false,
  className,
}: {
  title?: string
  description?: ReactNode
  actions?: ReactNode
  children: ReactNode
  /** Lets the content run to the edges, for tables and lists. */
  flush?: boolean
  className?: string
}) {
  const id = useId()
  return (
    <section
      aria-labelledby={title ? id : undefined}
      className={clsx('min-w-0 rounded-lg border border-line bg-surface', className)}
    >
      {title && (
        <header className="flex flex-wrap items-start justify-between gap-3 px-5 pt-4 pb-3">
          <div className="min-w-0">
            <h2 id={id} className="font-semibold">
              {title}
            </h2>
            {description && <div className="mt-0.5 text-[13px] text-muted">{description}</div>}
          </div>
          {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
        </header>
      )}
      <div className={clsx(!flush && 'px-5 pb-5', !flush && !title && 'pt-5')}>{children}</div>
    </section>
  )
}

/** Label and value pairs. Missing values are shown as such instead of leaving a gap. */
export function Facts({ items }: { items: [label: string, value: ReactNode][] }) {
  return (
    <dl className="grid grid-cols-[minmax(7rem,auto)_1fr] items-baseline gap-x-6 gap-y-2.5">
      {items.map(([label, value]) => (
        <div key={label} className="contents">
          <dt className="text-muted">{label}</dt>
          <dd className="min-w-0 break-words">
            {value ?? <span className="text-muted">Not set</span>}
          </dd>
        </div>
      ))}
    </dl>
  )
}
