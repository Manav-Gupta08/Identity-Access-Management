import { clsx } from 'clsx'
import { Check, Copy as CopyIcon } from 'lucide-react'
import { useEffect, useState } from 'react'
import { toast } from '@/stores/toasts'
import { Button, IconButton } from './Button'

function useCopy(value: string) {
  const [copied, setCopied] = useState(false)
  useEffect(() => {
    if (!copied) return
    const timer = setTimeout(() => setCopied(false), 1600)
    return () => clearTimeout(timer)
  }, [copied])
  async function copy() {
    try {
      await navigator.clipboard.writeText(value)
      setCopied(true)
    } catch {
      toast.error('The browser did not allow copying. Select the text and copy it yourself.')
    }
  }
  return { copied, copy }
}

/** An identifier or address in monospace with a button that copies it. */
export function Copyable({ value, label }: { value: string; label: string }) {
  const { copied, copy } = useCopy(value)
  return (
    <span className="inline-flex max-w-full min-w-0 items-center gap-1">
      <code className="min-w-0 font-mono text-[13px] break-all">{value}</code>
      <IconButton
        icon={copied ? Check : CopyIcon}
        label={copied ? 'Copied' : `Copy ${label}`}
        className="size-7!"
        onClick={() => void copy()}
      />
    </span>
  )
}

export function CodeBlock({
  code,
  label,
  className,
}: {
  code: string
  label: string
  className?: string
}) {
  const { copied, copy } = useCopy(code)
  return (
    <figure className={clsx('overflow-hidden rounded-md border border-line bg-bg', className)}>
      <figcaption className="flex items-center justify-between border-b border-line py-1 pr-1 pl-3.5 text-xs text-muted">
        {label}
        <Button
          size="sm"
          variant="ghost"
          icon={copied ? Check : CopyIcon}
          onClick={() => void copy()}
        >
          {copied ? 'Copied' : 'Copy'}
        </Button>
      </figcaption>
      {/* Focusable so that long lines can be scrolled with the keyboard. */}
      {/* oxlint-disable-next-line jsx-a11y/no-noninteractive-tabindex */}
      <pre tabIndex={0} className="overflow-x-auto p-3.5 font-mono text-[13px] leading-relaxed">
        {code}
      </pre>
    </figure>
  )
}
