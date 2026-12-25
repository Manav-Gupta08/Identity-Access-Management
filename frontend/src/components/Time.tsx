import { absolute, relative } from '@/services/format'

/** Shows how long ago something happened, with the exact moment on hover. */
export function Time({ at }: { at: string | undefined }) {
  if (!at) return <span className="text-muted">Never</span>
  return (
    <time dateTime={at} title={absolute(at)} className="whitespace-nowrap">
      {relative(at)}
    </time>
  )
}

export function Moment({ at }: { at: string }) {
  return (
    <time dateTime={at} className="whitespace-nowrap">
      {absolute(at)}
    </time>
  )
}
