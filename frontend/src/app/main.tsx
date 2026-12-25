import { QueryClientProvider } from '@tanstack/react-query'
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { RouterProvider } from 'react-router/dom'
import { Toaster } from '@/components/Toaster'
import { StepUpDialog } from '@/features/auth/StepUpDialog'
import '@/styles/index.css'
import { queryClient } from './queryClient'
import { router } from './router'

const root = document.getElementById('root')
if (!root) throw new Error('The page has no root element')

createRoot(root).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
      <StepUpDialog />
      <Toaster />
    </QueryClientProvider>
  </StrictMode>,
)
