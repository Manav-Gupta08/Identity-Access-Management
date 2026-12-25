import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { routes } from '@/app/router'
import { Toaster } from '@/components/Toaster'
import { StepUpDialog } from '@/features/auth/StepUpDialog'

/** Starts the whole application at an address, with the real routes and a fresh cache. */
export function renderApp(address: string) {
  const router = createMemoryRouter(routes, { initialEntries: [address] })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
      <StepUpDialog />
      <Toaster />
    </QueryClientProvider>,
  )
  return { router, user: userEvent.setup() }
}
