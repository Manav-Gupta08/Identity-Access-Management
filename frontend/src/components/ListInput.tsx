import { X } from 'lucide-react'
import { useState } from 'react'
import { Button } from './Button'
import { Field } from './Field'

interface ListInputProps {
  label: string
  hint?: string
  error?: string | undefined
  placeholder?: string
  value: string[]
  onChange: (value: string[]) => void
  /** Explains why an entry cannot be added, or returns nothing when it can. */
  check?: (entry: string) => string | undefined
  mono?: boolean
}

/** Edits a list of short values. Enter or a comma adds one, and pasting several adds them all. */
export function ListInput({
  label,
  hint,
  error,
  placeholder,
  value,
  onChange,
  check,
  mono = false,
}: ListInputProps) {
  const [draft, setDraft] = useState('')
  const [problem, setProblem] = useState<string>()

  function add(text: string) {
    const entries = text
      .split(/[\s,]+/)
      .map((entry) => entry.trim())
      .filter(Boolean)
    if (entries.length === 0) return
    const refusal = entries.map((entry) => check?.(entry)).find(Boolean)
    if (refusal) {
      setProblem(refusal)
      return
    }
    setProblem(undefined)
    setDraft('')
    onChange([...new Set([...value, ...entries])])
  }

  return (
    <div className="grid gap-2">
      <Field label={label} hint={hint} error={problem ?? error}>
        {(control) => (
          <div className="flex gap-2">
            <input
              {...control}
              className={mono ? 'control font-mono text-[13px]' : 'control'}
              placeholder={placeholder}
              value={draft}
              onChange={(event) => setDraft(event.target.value)}
              onKeyDown={(event) => {
                if (event.key !== 'Enter' && event.key !== ',') return
                event.preventDefault()
                add(draft)
              }}
              // A value left in the box would otherwise be lost when the form is saved.
              onBlur={() => add(draft)}
            />
            <Button onClick={() => add(draft)}>Add</Button>
          </div>
        )}
      </Field>
      {value.length > 0 && (
        <ul className="flex flex-wrap gap-1.5" aria-label={label}>
          {value.map((entry) => (
            <li
              key={entry}
              className="flex max-w-full items-center gap-1 rounded border border-line bg-elevated py-0.5 pr-0.5 pl-2"
            >
              <span className={mono ? 'truncate font-mono text-xs' : 'truncate text-[13px]'}>
                {entry}
              </span>
              <button
                type="button"
                className="grid size-5 place-items-center rounded text-muted hover:bg-hover hover:text-text"
                aria-label={`Remove ${entry}`}
                onClick={() => onChange(value.filter((other) => other !== entry))}
              >
                <X className="size-3.5" aria-hidden />
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
