import { clsx } from 'clsx'
import {
  CircleCheck,
  CircleX,
  Info,
  LoaderCircle,
  type LucideIcon,
  TriangleAlert,
} from 'lucide-react'
import type { ReactNode } from 'react'
import { hasCode, messageOf } from '@/services/problems'
import { Button } from './Button'

export function Spinner({ label = 'Loading' }: { label?: string }) {
  return (
    <div role="status" className="grid place-items-center py-16 text-muted">
      <LoaderCircle className="size-5 animate-spin" aria-hidden />
      <span className="sr-only">{label}</span>
    </div>
  )
}

const tones = {
  info: { icon: Info, edge: 'border-l-secondary', ink: 'text-secondary' },
  success: { icon: CircleCheck, edge: 'border-l-success', ink: 'text-success' },
  warning: { icon: TriangleAlert, edge: 'border-l-warning', ink: 'text-warning' },
  danger: { icon: CircleX, edge: 'border-l-danger', ink: 'text-danger-text' },
}

export function Notice({
  tone,
  title,
  text,
  children,
  className,
}: {
  tone: keyof typeof tones
  title?: string
  text?: ReactNode
  children?: ReactNode
  className?: string
}) {
  const { icon: Icon, edge, ink } = tones[tone]
  return (
    <div
      role={tone === 'danger' ? 'alert' : 'status'}
      className={clsx(
        'flex gap-3 rounded-md border border-l-2 border-line bg-elevated px-3.5 py-3',
        edge,
        className,
      )}
    >
      <Icon className={clsx('mt-0.5 size-4 shrink-0', ink)} aria-hidden />
      <div className="grid min-w-0 flex-1 gap-1">
        {title && <p className="font-medium">{title}</p>}
        {text && <div className={title ? 'text-muted' : undefined}>{text}</div>}
        {children}
      </div>
    </div>
  )
}

export function EmptyState({
  icon: Icon,
  title,
  children,
  action,
}: {
  icon: LucideIcon
  title: string
  children?: ReactNode
  action?: ReactNode
}) {
  return (
    <div className="grid justify-items-center gap-1 px-6 py-12 text-center">
      <Icon className="mb-2 size-6 text-muted" aria-hidden />
      <p className="font-medium">{title}</p>
      {children && <div className="max-w-md text-muted">{children}</div>}
      {action && <div className="mt-4">{action}</div>}
    </div>
  )
}

export function ErrorState({ error, retry }: { error: unknown; retry?: () => void }) {
  // Asking again does not bring back something that does not exist.
  const repeatable = retry && !hasCode(error, 'not_found')
  return (
    <div role="alert">
      <EmptyState
        icon={TriangleAlert}
        title="This could not be loaded"
        action={repeatable && <Button onClick={retry}>Try again</Button>}
      >
        {messageOf(error)}
      </EmptyState>
    </div>
  )
}

export function Skeleton({ className }: { className?: string }) {
  return <div className={clsx('animate-pulse rounded bg-hover', className)} aria-hidden />
}
