import { useQueryClient, useSuspenseQuery } from '@tanstack/react-query'
import { useCallback } from 'react'
import { useNavigate } from 'react-router'
import { servedByBackend, sessionQuery } from '@/services/session'
import type { ActiveSession } from '@/services/types'

/** The signed-in session. Only for screens inside the application layout, which guarantees one. */
export function useSession(): ActiveSession {
  const { data } = useSuspenseQuery(sessionQuery)
  if (!data.authenticated) throw new Error('This screen needs a signed-in session')
  return data
}

/**
 * Tells whether the session holds a permission. It only decides what to show: the server checks
 * every request again.
 */
export function useCan(): (permission: string) => boolean {
  const { permissions } = useSession()
  return (permission) => permissions.includes(permission)
}

/** Continues after signing in or out, dropping everything cached for the previous session. */
export function useEnter(): (path: string) => Promise<void> {
  const client = useQueryClient()
  const navigate = useNavigate()
  return useCallback(
    async (path: string) => {
      client.removeQueries({ predicate: (query) => query.queryKey[0] !== 'session' })
      const session = await client.fetchQuery({ ...sessionQuery, staleTime: 0 })
      if (session.authenticated && session.requiredActions.length > 0) {
        // The account needs finishing first; the page there continues to the original target.
        await navigate(`/account/security?continue=${encodeURIComponent(path)}`, { replace: true })
      } else if (servedByBackend(path)) {
        window.location.assign(path)
      } else {
        await navigate(path, { replace: true })
      }
    },
    [client, navigate],
  )
}
