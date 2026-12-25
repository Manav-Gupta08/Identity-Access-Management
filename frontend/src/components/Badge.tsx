import { clsx } from 'clsx'
import type { ReactNode } from 'react'

export type Tone = 'neutral' | 'primary' | 'success' | 'warning' | 'danger'

const dots: Record<Tone, string> = {
  neutral: 'bg-muted',
  primary: 'bg-primary',
  success: 'bg-success',
  warning: 'bg-warning',
  danger: 'bg-danger',
}

/** A state. The colored dot supports the word and never replaces it. */
export function Status({ tone, children }: { tone: Tone; children: ReactNode }) {
  return (
    <span className="inline-flex items-center gap-1.5 whitespace-nowrap">
      <span className={clsx('size-1.5 rounded-full', dots[tone])} aria-hidden />
      {children}
    </span>
  )
}

export function Tag({ children, mono = false }: { children: ReactNode; mono?: boolean }) {
  return (
    <span
      className={clsx(
        'inline-flex max-w-full items-center rounded border border-line bg-elevated px-1.5 py-0.5 text-xs whitespace-nowrap text-muted',
        mono && 'font-mono',
      )}
    >
      <span className="truncate">{children}</span>
    </span>
  )
}

export function Avatar({ name }: { name: string }) {
  const words = name.trim().split(/\s+/)
  const initials = [words[0], words.length > 1 ? words.at(-1) : undefined]
    .map((word) => word?.charAt(0) ?? '')
    .join('')
  return (
    <span
      className="grid size-8 shrink-0 place-items-center rounded-full border border-line bg-elevated text-xs font-semibold text-muted uppercase"
      aria-hidden
    >
      {initials}
    </span>
  )
}
