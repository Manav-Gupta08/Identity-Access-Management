import { QueryClient } from '@tanstack/react-query'
import { ApiError, listenForSessionLoss } from '@/services/http'
import { sessionQuery } from '@/services/session'

export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 15_000,
      // Asking again does not change a refusal; only a failed connection or server is worth it.
      retry: (failures, error) =>
        failures < 2 && !(error instanceof ApiError && error.status < 500),
    },
  },
})

// The layout watches the session and leads to the sign-in or set-up page once it changed.
listenForSessionLoss(() => void queryClient.invalidateQueries({ queryKey: sessionQuery.queryKey }))
