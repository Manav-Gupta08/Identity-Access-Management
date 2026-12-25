import { clsx } from 'clsx'
import type { LucideIcon } from 'lucide-react'
import { type KeyboardEvent, type ReactNode, useEffect, useId, useRef, useState } from 'react'

export interface MenuItem {
  label: string
  icon?: LucideIcon
  danger?: boolean
  disabled?: boolean
  onSelect: () => void
}

interface MenuProps {
  /** Renders the button that opens the menu. */
  trigger: (props: {
    'aria-haspopup': 'menu'
    'aria-expanded': boolean
    'aria-controls': string
    onClick: () => void
  }) => ReactNode
  items: MenuItem[]
  header?: ReactNode
  align?: 'left' | 'right'
  /** Opens upwards, for triggers at the bottom of the screen. */
  up?: boolean
  className?: string
}

/** A menu button following the WAI-ARIA pattern: arrows move, Escape closes and returns focus. */
export function Menu({
  trigger,
  items,
  header,
  align = 'right',
  up = false,
  className,
}: MenuProps) {
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)
  const list = useRef<HTMLDivElement>(null)
  const id = useId()

  useEffect(() => {
    if (!open) return
    list.current?.querySelector<HTMLElement>('[role=menuitem]:not(:disabled)')?.focus()
    const outside = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false)
    }
    document.addEventListener('pointerdown', outside)
    return () => document.removeEventListener('pointerdown', outside)
  }, [open])

  function close() {
    setOpen(false)
    root.current?.querySelector<HTMLElement>('[aria-haspopup=menu]')?.focus()
  }

  function onKeyDown(event: KeyboardEvent) {
    const entries = [
      ...(list.current?.querySelectorAll<HTMLElement>('[role=menuitem]:not(:disabled)') ?? []),
    ]
    const index = entries.indexOf(document.activeElement as HTMLElement)
    const target = {
      ArrowDown: entries[(index + 1) % entries.length],
      ArrowUp: entries.at(index - 1),
      Home: entries[0],
      End: entries.at(-1),
    }[event.key]
    if (target) {
      event.preventDefault()
      target.focus()
    } else if (event.key === 'Escape') {
      event.stopPropagation()
      close()
    } else if (event.key === 'Tab') {
      setOpen(false)
    }
  }

  return (
    <div ref={root} className={clsx('relative', className)}>
      {trigger({
        'aria-haspopup': 'menu',
        'aria-expanded': open,
        'aria-controls': id,
        onClick: () => setOpen(!open),
      })}
      {open && (
        <div
          className={clsx(
            'absolute z-30 max-h-80 min-w-52 overflow-y-auto rounded-lg border border-line bg-elevated p-1 shadow-float',
            align === 'right' ? 'right-0' : 'left-0',
            up ? 'bottom-full mb-1.5' : 'top-full mt-1.5',
          )}
        >
          {header && <div className="px-2.5 pt-1.5 pb-2">{header}</div>}
          <div ref={list} id={id} role="menu" tabIndex={-1} onKeyDown={onKeyDown}>
            {items.map(({ label, icon: Icon, danger, disabled, onSelect }) => (
              <button
                key={label}
                type="button"
                role="menuitem"
                tabIndex={-1}
                disabled={disabled}
                className={clsx(
                  'flex w-full items-center gap-2.5 rounded-md px-2.5 py-1.5 text-left hover:not-disabled:bg-hover focus-visible:bg-hover focus-visible:outline-offset-[-2px] disabled:opacity-50',
                  danger && 'text-danger-text',
                )}
                onClick={() => {
                  close()
                  onSelect()
                }}
              >
                {Icon && <Icon className="size-4 shrink-0 opacity-80" aria-hidden />}
                <span className="truncate">{label}</span>
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
  )
}
