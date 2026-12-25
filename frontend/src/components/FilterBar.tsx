import type { ReactNode } from 'react'

export function FilterBar({ children }: { children: ReactNode }) {
  return <div className="flex flex-wrap items-center gap-2 px-5 py-4">{children}</div>
}

export function FilterSelect({
  label,
  value,
  onChange,
  options,
  all,
}: {
  label: string
  value: string
  onChange: (value: string) => void
  options: [value: string, label: string][]
  /** The choice that applies no filter. Leave out when one option is always chosen. */
  all?: string
}) {
  return (
    <select
      aria-label={label}
      className="control w-auto max-w-56"
      value={value}
      onChange={(event) => onChange(event.target.value)}
    >
      {all && <option value="">{all}</option>}
      {options.map(([key, name]) => (
        <option key={key} value={key}>
          {name}
        </option>
      ))}
    </select>
  )
}
