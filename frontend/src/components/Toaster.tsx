import { CircleCheck, CircleX, X } from 'lucide-react'
import { useEffect } from 'react'
import { type Toast, useToasts } from '@/stores/toasts'

function Message({ toast }: { toast: Toast }) {
  const dismiss = useToasts((state) => state.dismiss)
  const failed = toast.tone === 'error'
  useEffect(() => {
    const timer = setTimeout(() => dismiss(toast.id), failed ? 9000 : 4500)
    return () => clearTimeout(timer)
  }, [toast.id, failed, dismiss])
  const Icon = failed ? CircleX : CircleCheck
  return (
    <li className="pointer-events-auto flex items-start gap-2.5 rounded-lg border border-line bg-elevated py-2.5 pr-2 pl-3.5 shadow-float">
      <Icon
        className={`mt-0.5 size-4 shrink-0 ${failed ? 'text-danger-text' : 'text-success'}`}
        aria-hidden
      />
      <span className="min-w-0 flex-1 break-words">{toast.message}</span>
      <button
        type="button"
        aria-label="Dismiss"
        className="grid size-6 place-items-center rounded text-muted hover:text-text"
        onClick={() => dismiss(toast.id)}
      >
        <X className="size-4" aria-hidden />
      </button>
    </li>
  )
}

export function Toaster() {
  const toasts = useToasts((state) => state.toasts)
  return (
    <ul
      aria-live="polite"
      className="pointer-events-none fixed right-4 bottom-4 z-50 grid w-[min(24rem,calc(100vw-2rem))] gap-2"
    >
      {toasts.map((toast) => (
        <Message key={toast.id} toast={toast} />
      ))}
    </ul>
  )
}
