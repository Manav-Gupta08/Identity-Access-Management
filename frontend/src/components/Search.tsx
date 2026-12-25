import { Search as SearchIcon } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'

/** A search box that reports what was typed once typing pauses. */
export function Search({
  label,
  value,
  onChange,
  className = 'w-full sm:w-72',
}: {
  label: string
  value: string
  onChange: (value: string) => void
  className?: string
}) {
  const [text, setText] = useState(value)
  const [applied, setApplied] = useState(value)
  // The filter can also change from outside, such as through the back button.
  if (applied !== value) {
    setApplied(value)
    setText(value)
  }
  const report = useRef(onChange)
  useEffect(() => {
    report.current = onChange
  })
  useEffect(() => {
    if (text.trim() === value) return
    const timer = setTimeout(() => report.current(text.trim()), 250)
    return () => clearTimeout(timer)
  }, [text, value])
  return (
    <div className={`relative ${className}`}>
      <SearchIcon
        className="pointer-events-none absolute top-2.5 left-3 size-4 text-muted"
        aria-hidden
      />
      <input
        type="search"
        aria-label={label}
        placeholder={label}
        className="control pl-9"
        value={text}
        onChange={(event) => setText(event.target.value)}
      />
    </div>
  )
}
