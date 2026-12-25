import { screen, waitFor } from '@testing-library/react'
import { HttpResponse } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { anonymous, answer, problem, serveSession, signedIn } from '@/test/server'
import { renderApp } from '@/test/renderApp'

const noContent = () => new HttpResponse(null, { status: 204 })

beforeEach(() => {
  answer('get', '/me/applications', [])
})

describe('signing in', () => {
  it('sends visitors to the sign-in page and back to where they were going', async () => {
    const session = serveSession(anonymous)
    let sent: unknown
    answer('post', '/auth/login', async (request) => {
      sent = await request.json()
      session.set(signedIn([]))
      return HttpResponse.json({ status: 'AUTHENTICATED' })
    })
    const { router, user } = renderApp('/account/applications')
    await user.type(await screen.findByLabelText('Email'), 'ada@acme.test')
    await user.type(screen.getByLabelText('Password'), 'correct horse battery')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('No applications yet')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/account/applications')
    expect(sent).toEqual({ email: 'ada@acme.test', password: 'correct horse battery' })
  })

  it('checks the form before asking the server', async () => {
    serveSession(anonymous)
    const { user } = renderApp('/login')
    await user.type(await screen.findByLabelText('Email'), 'ada')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('Enter your email address')).toBeInTheDocument()
    expect(screen.getByText('Enter your password')).toBeInTheDocument()
  })

  it('shows a refusal without saying which part was wrong', async () => {
    serveSession(anonymous)
    answer('post', '/auth/login', () =>
      problem(401, 'invalid_credentials', 'The email or password is incorrect'),
    )
    const { user } = renderApp('/login')
    await user.type(await screen.findByLabelText('Email'), 'ada@acme.test')
    await user.type(screen.getByLabelText('Password'), 'wrong')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('The email or password is incorrect')
  })

  it('asks for the second factor and accepts a recovery code instead', async () => {
    const session = serveSession(anonymous)
    answer('post', '/auth/login', {
      status: 'CHALLENGE_REQUIRED',
      methods: ['TOTP', 'RECOVERY_CODE'],
    })
    let sent: unknown
    answer('post', '/auth/login/code', async (request) => {
      sent = await request.json()
      session.set(signedIn([]))
      return HttpResponse.json({ status: 'AUTHENTICATED' })
    })
    const { user } = renderApp('/login')
    await user.type(await screen.findByLabelText('Email'), 'ada@acme.test')
    await user.type(screen.getByLabelText('Password'), 'correct horse battery')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByLabelText('Authenticator code')).toHaveFocus()
    await user.click(screen.getByRole('button', { name: 'Use a recovery code' }))
    await user.type(screen.getByLabelText('Recovery code'), 'abcd-efgh')
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByText('No applications yet')).toBeInTheDocument()
    expect(sent).toEqual({ method: 'RECOVERY_CODE', value: 'abcd-efgh' })
  })

  it('starts over when the attempt has expired', async () => {
    serveSession(anonymous)
    answer('post', '/auth/login', { status: 'CHALLENGE_REQUIRED', methods: ['TOTP'] })
    answer('post', '/auth/login/code', () =>
      problem(401, 'login_expired', 'This sign-in attempt has expired. Start again'),
    )
    const { user } = renderApp('/login')
    await user.type(await screen.findByLabelText('Email'), 'ada@acme.test')
    await user.type(screen.getByLabelText('Password'), 'correct horse battery')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    await user.type(await screen.findByLabelText('Authenticator code'), '123456')
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByLabelText('Password')).toBeInTheDocument()
    expect(screen.getByText(/attempt has expired/)).toBeInTheDocument()
  })

  it('offers a new verification link', async () => {
    serveSession(anonymous)
    answer('post', '/auth/login', () => problem(403, 'email_not_verified', 'Verify your email'))
    answer('post', '/auth/email/resend', noContent)
    const { user } = renderApp('/login')
    await user.type(await screen.findByLabelText('Email'), 'ada@acme.test')
    await user.type(screen.getByLabelText('Password'), 'correct horse battery')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    await user.click(await screen.findByRole('button', { name: 'Send a new link' }))
    expect(await screen.findByText(/a new link is on its way/)).toBeInTheDocument()
  })

  it('never continues to another site', async () => {
    serveSession(signedIn([]))
    const { router } = renderApp('/login?continue=https://evil.example/')
    expect(await screen.findByText('No applications yet')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/account/applications')
  })

  it('leads to the account page until required actions are done', async () => {
    serveSession(signedIn([], { requiredActions: ['ENROLL_MFA'] }))
    answer('get', '/me/mfa', { totpEnabled: false, recoveryCodesRemaining: 0, passkeys: [] })
    const { router } = renderApp('/account/applications')
    expect(await screen.findByText('Set up a second factor')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/account/security')
    expect(screen.queryByRole('navigation', { name: 'My account' })).not.toBeInTheDocument()
  })
})

describe('registering an organization', () => {
  it('suggests an identifier and shows server complaints next to the field', async () => {
    serveSession(anonymous)
    answer('post', '/auth/register', () =>
      problem(400, 'validation_failed', 'The request is not valid', {
        errors: [{ field: 'organizationSlug', message: 'is already taken' }],
      }),
    )
    const { user } = renderApp('/register')
    await user.type(await screen.findByLabelText('Organization name'), 'Acme Corp')
    expect(screen.getByLabelText('Organization identifier')).toHaveValue('acme-corp')
    await user.type(screen.getByLabelText('Your name'), 'Ada')
    await user.type(screen.getByLabelText('Email'), 'ada@acme.test')
    await user.type(screen.getByLabelText('Password'), 'short')
    await user.click(screen.getByRole('button', { name: 'Create organization' }))
    expect(await screen.findByText('Use at least 8 characters')).toBeInTheDocument()
    await user.type(screen.getByLabelText('Password'), ' but longer now')
    await user.click(screen.getByRole('button', { name: 'Create organization' }))
    await waitFor(() =>
      expect(screen.getByLabelText('Organization identifier')).toHaveAccessibleDescription(
        /Is already taken/,
      ),
    )
  })

  it('says so when registration is closed', async () => {
    serveSession({ ...anonymous, registrationEnabled: false })
    renderApp('/register')
    expect(await screen.findByText('Registration is closed')).toBeInTheDocument()
  })
})

describe('links from email', () => {
  it('removes the token from the address and uses it only on request', async () => {
    let token: unknown
    answer('post', '/auth/email/verify', async (request) => {
      token = ((await request.json()) as { token: string }).token
      return noContent()
    })
    serveSession(anonymous)
    const { router, user } = renderApp('/verify-email#token=secret-1')
    const button = await screen.findByRole('button', { name: 'Verify email' })
    expect(router.state.location.hash).toBe('')
    expect(token).toBeUndefined()
    await user.click(button)
    expect(await screen.findByText('Email verified')).toBeInTheDocument()
    expect(token).toBe('secret-1')
  })
  it('explains that the link moves the account to another address', async () => {
    answer('post', '/auth/email/verify', noContent)
    serveSession(anonymous)
    const { user } = renderApp('/verify-email#token=secret-2&change=1')
    await user.click(await screen.findByRole('button', { name: 'Use this address' }))
    expect(await screen.findByText('Email address changed')).toBeInTheDocument()
  })
})
