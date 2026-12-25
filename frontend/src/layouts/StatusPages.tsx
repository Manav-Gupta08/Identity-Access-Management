import { Compass, TriangleAlert } from 'lucide-react'
import { useRouteError } from 'react-router'
import { Button, ButtonLink } from '@/components/Button'
import { EmptyState } from '@/components/Feedback'
import { PageHeader } from '@/components/Panel'
import { messageOf } from '@/services/problems'

export function NotFoundPage() {
  return (
    <>
      <PageHeader title="Page not found" />
      <EmptyState
        icon={Compass}
        title="Nothing lives at this address"
        action={<ButtonLink to="/">Go to the start page</ButtonLink>}
      >
        The link may be outdated, or the item may have been removed.
      </EmptyState>
    </>
  )
}

/** Replaces the screen when something throws while loading or rendering. */
export function CrashPage() {
  const error = useRouteError()
  return (
    <main className="grid min-h-dvh place-items-center">
      <EmptyState
        icon={TriangleAlert}
        title="This page stopped working"
        action={
          <Button variant="primary" onClick={() => window.location.reload()}>
            Reload the page
          </Button>
        }
      >
        {messageOf(error)}
      </EmptyState>
    </main>
  )
}
