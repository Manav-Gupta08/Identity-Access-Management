import { screen, waitFor } from '@testing-library/react'
import { HttpResponse } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { answer, problem, serveSession, signedIn } from '@/test/server'
import { renderApp } from '@/test/renderApp'

beforeEach(() => {
  serveSession(signedIn())
  answer('get', '/me', {
    id: 'user-1',
    email: 'ada@acme.test',
    displayName: 'Ada Lovelace',
    mfaEnabled: false,
    createdAt: new Date().toISOString(),
  })
})

describe('changing the email address', () => {
  it('points to the inbox of the new address and keeps the current one until then', async () => {
    let sent: unknown
    answer('post', '/me/email', async (request) => {
      sent = await request.json()
      return new HttpResponse(null, { status: 202 })
    })
    const { user } = renderApp('/account')
    await user.type(await screen.findByLabelText('New email address'), 'ada@new.test')
    await user.click(screen.getByRole('button', { name: 'Change address' }))
    expect(await screen.findByText(/We sent a message to ada@new.test/)).toBeInTheDocument()
    expect(screen.getByText('You sign in as ada@acme.test.')).toBeInTheDocument()
    expect(sent).toEqual({ email: 'ada@new.test' })
  })

  it('shows a refusal next to the field or above the form', async () => {
    const { user } = renderApp('/account')
    const field = await screen.findByLabelText('New email address')
    const submit = screen.getByRole('button', { name: 'Change address' })

    await user.type(field, 'ada')
    await user.click(submit)
    expect(field).toHaveAccessibleDescription('Enter a valid email address')

    answer('post', '/me/email', () =>
      problem(400, 'validation_failed', 'This is your address already', {
        errors: [{ field: 'email', message: 'This is your address already' }],
      }),
    )
    await user.type(field, '@acme.test')
    await user.click(submit)
    await waitFor(() => expect(field).toHaveAccessibleDescription('This is your address already'))

    answer('post', '/me/email', () =>
      problem(422, 'policy_violation', 'Acme does not allow addresses at this domain'),
    )
    await user.click(submit)
    expect(await screen.findByRole('alert')).toHaveTextContent('Acme does not allow addresses')
  })
})
