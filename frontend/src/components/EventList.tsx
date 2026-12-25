import { ShieldCheck } from 'lucide-react'
import { humanize } from '@/services/format'
import type { AuditEvent, Severity } from '@/services/types'
import { Status, type Tone } from './Badge'
import { EmptyState } from './Feedback'
import { Time } from './Time'

export const severityTone: Record<Severity, Tone> = {
  INFO: 'neutral',
  WARNING: 'warning',
  CRITICAL: 'danger',
}

/** Audit events as a compact feed: what happened, to whom, by whom and when. */
export function EventList({ events, empty }: { events: AuditEvent[]; empty: string }) {
  if (events.length === 0) return <EmptyState icon={ShieldCheck} title={empty} />
  return (
    <ul className="divide-y divide-line border-t border-line">
      {events.map((event) => (
        <li key={event.id} className="flex items-start justify-between gap-4 px-5 py-3">
          <div className="min-w-0">
            <p className="font-medium">
              <Status tone={severityTone[event.severity]}>{humanize(event.type)}</Status>
            </p>
            <p className="mt-0.5 truncate pl-3 text-[13px] text-muted">
              {[event.target, event.actor && event.actor !== event.target && `by ${event.actor}`]
                .filter(Boolean)
                .join(' ') || 'System'}
            </p>
          </div>
          <span className="text-[13px] text-muted">
            <Time at={event.occurredAt} />
          </span>
        </li>
      ))}
    </ul>
  )
}
