const relativeFormat = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' })
const absoluteFormat = new Intl.DateTimeFormat(undefined, {
  dateStyle: 'medium',
  timeStyle: 'medium',
})
const numberFormat = new Intl.NumberFormat()

const steps: [Intl.RelativeTimeFormatUnit, number][] = [
  ['year', 31_536_000],
  ['month', 2_592_000],
  ['week', 604_800],
  ['day', 86_400],
  ['hour', 3_600],
  ['minute', 60],
]

export function relative(at: string, now = Date.now()): string {
  const seconds = Math.round((new Date(at).getTime() - now) / 1000)
  for (const [unit, size] of steps) {
    if (Math.abs(seconds) >= size) return relativeFormat.format(Math.round(seconds / size), unit)
  }
  return seconds > 0 ? 'in a moment' : 'just now'
}

export const absolute = (at: string) => absoluteFormat.format(new Date(at))

export const count = (value: number) => numberFormat.format(value)

export const plural = (value: number, one: string, many = `${one}s`) =>
  `${count(value)} ${value === 1 ? one : many}`

/** Turns LOGIN_AFTER_FAILURES or wrong_password into "Login after failures" or "Wrong password". */
export function humanize(code: string): string {
  const words = code.replaceAll(/[_.]/g, ' ').toLowerCase()
  return words.charAt(0).toUpperCase() + words.slice(1)
}

export function minutes(value: number): string {
  if (value % 1440 === 0) return plural(value / 1440, 'day')
  if (value % 60 === 0) return plural(value / 60, 'hour')
  return plural(value, 'minute')
}
