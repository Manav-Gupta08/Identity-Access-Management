import { useQuery } from '@tanstack/react-query'
import { Check } from 'lucide-react'
import { Navigate, useSearchParams } from 'react-router'
import { Button, ButtonLink } from '@/components/Button'
import { ErrorState, Spinner } from '@/components/Feedback'
import { useEnter } from '@/hooks/useSession'
import { AuthPage } from '@/layouts/AuthLayout'
import { http } from '@/services/http'
import { describeScope } from '@/services/scopes'
import { safeContinue, sessionQuery } from '@/services/session'
import type { ConsentRequest } from '@/services/types'
import { StepUpForm } from './StepUpForm'

/** Full-page confirmation, for applications that require a stronger or more recent sign-in. */
export function StepUpPage() {
  const [params] = useSearchParams()
  const enter = useEnter()
  return (
    <AuthPage
      title="Confirm it is you"
      description="The application you are opening asks for a stronger or more recent sign-in."
    >
      <StepUpForm onDone={() => void enter(safeContinue(params.get('continue')))} />
    </AuthPage>
  )
}

/**
 * Asks before an application receives data for the first time. The answer is a plain form post,
 * because the response redirects the browser back to the application.
 */
export function ConsentPage() {
  const [params] = useSearchParams()
  const clientId = params.get('client_id') ?? ''
  const scope = params.get('scope') ?? ''
  const state = params.get('state') ?? ''
  const session = useQuery(sessionQuery)
  const request = useQuery({
    queryKey: ['consent-request', clientId, scope],
    queryFn: () => http.get<ConsentRequest>('/api/v1/me/consent-request', { clientId, scope }),
    enabled: session.data?.authenticated === true,
    staleTime: 0,
  })

  if (session.data && !session.data.authenticated) return <Navigate to="/login" replace />
  if (request.isError) return <ErrorState error={request.error} />
  if (!request.data || !session.data?.authenticated) return <Spinner />

  const { applicationName, organizationName, scopes, approved } = request.data
  const shown = [...new Set([...approved, ...scopes])]
  return (
    <AuthPage
      title={`${applicationName} wants to access your account`}
      description={
        <>
          Signed in as {session.data.user.email}, a member of {organizationName}.
        </>
      }
    >
      <div className="rounded-lg border border-line bg-surface px-5 py-4">
        <p className="text-[13px] font-medium text-muted">It will be able to</p>
        <ul className="mt-2.5 grid gap-2">
          {shown.map((item) => (
            <li key={item} className="flex gap-2.5">
              <Check className="mt-0.5 size-4 shrink-0 text-success" aria-hidden />
              <span>
                {describeScope(item)}
                {approved.includes(item) && <span className="text-muted"> (already allowed)</span>}
              </span>
            </li>
          ))}
        </ul>
      </div>
      <p className="text-[13px] text-muted">
        You can withdraw this at any time under My account, Applications.
      </p>
      <div className="grid grid-cols-2 gap-2">
        <form method="post" action="/oauth2/authorize" className="contents">
          <input type="hidden" name="client_id" value={clientId} />
          <input type="hidden" name="state" value={state} />
          <Button type="submit">Decline</Button>
        </form>
        <form method="post" action="/oauth2/authorize" className="contents">
          <input type="hidden" name="client_id" value={clientId} />
          <input type="hidden" name="state" value={state} />
          {scopes.map((item) => (
            <input key={item} type="hidden" name="scope" value={item} />
          ))}
          <Button type="submit" variant="primary">
            Allow
          </Button>
        </form>
      </div>
    </AuthPage>
  )
}

const authorizationErrors: Record<string, string> = {
  invalid_request: 'The application sent an incomplete or malformed sign-in request.',
  unauthorized_client: 'This application is not allowed to sign people in this way.',
  access_denied: 'You do not have access to this application.',
  invalid_scope: 'The application asked for access it is not registered for.',
}

export function AuthorizationErrorPage() {
  const [params] = useSearchParams()
  const code = params.get('error') ?? 'invalid_request'
  return (
    <AuthPage
      title="Sign-in could not continue"
      description={authorizationErrors[code] ?? authorizationErrors.invalid_request}
    >
      <p className="text-muted">
        Go back to the application and try again. If it keeps happening, tell its administrator the
        code <code className="font-mono text-[13px] text-text">{code}</code>.
      </p>
      <ButtonLink to="/account/applications">See your applications</ButtonLink>
    </AuthPage>
  )
}

export function SignedOutPage() {
  return (
    <AuthPage title="You are signed out" description="Your session on this device has ended.">
      <ButtonLink to="/login" variant="primary">
        Sign in again
      </ButtonLink>
    </AuthPage>
  )
}
