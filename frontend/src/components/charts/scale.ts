/** Picks about four round tick values that cover the data. Counts never get fractional ticks. */
export function niceScale(highest: number): { ticks: number[]; max: number } {
  const rough = Math.max(1, highest) / 4
  const magnitude = 10 ** Math.floor(Math.log10(rough))
  const step = Math.max(
    1,
    ([1, 2, 5, 10].find((factor) => factor * magnitude >= rough) ?? 10) * magnitude,
  )
  const max = Math.max(step * Math.ceil(Math.max(1, highest) / step), step)
  const ticks = Array.from({ length: Math.round(max / step) + 1 }, (_, index) => index * step)
  return { ticks, max }
}
