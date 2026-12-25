import { useState } from 'react'

const DAY = 86_400_000
const options: [value: string, label: string][] = [
  ['1', 'Last 24 hours'],
  ['7', 'Last 7 days'],
  ['30', 'Last 30 days'],
  ['90', 'Last 90 days'],
  ['all', 'All time'],
]

/** Turns a chosen period into a start time, counted from when the screen was opened. */
export function usePeriod(chosen: string) {
  const [opened] = useState(() => Date.now())
  const value = options.some(([key]) => key === chosen) ? chosen : '30'
  const from = value === 'all' ? undefined : new Date(opened - Number(value) * DAY).toISOString()
  return { value, options, from }
}
