import { useCallback } from 'react'
import { useSearchParams } from 'react-router'

/**
 * Keeps list filters in the address, so a filtered list can be bookmarked, shared and returned to
 * with the back button. Changing a filter goes back to the first page.
 */
export function useFilters() {
  const [params, setParams] = useSearchParams()
  const get = (name: string) => params.get(name) ?? ''
  const set = useCallback(
    (changes: Record<string, string | number | undefined>) =>
      setParams(
        (current) => {
          const next = new URLSearchParams(current)
          if (!('page' in changes)) next.delete('page')
          for (const [name, value] of Object.entries(changes)) {
            if (value === undefined || value === '' || value === 0) next.delete(name)
            else next.set(name, String(value))
          }
          return next
        },
        { replace: true, preventScrollReset: true },
      ),
    [setParams],
  )
  return {
    get,
    set,
    page: Math.max(0, Number(params.get('page')) || 0),
    has: (name: string) => params.has(name),
  }
}
