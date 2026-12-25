import { screen, within } from '@testing-library/react'
import { HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { answer, everything, problem, serveSession, signedIn } from '@/test/server'
import { renderApp } from '@/test/renderApp'

const member = {
  id: 'user-2',
  email: 'grace@acme.test',
  displayName: 'Grace Hopper',
  status: 'ACTIVE',
  locked: false,
  mfaEnabled: true,
  attributes: {},
  roles: [],
  createdAt: new Date().toISOString(),
}
const menu = async () => {
  const navigation = await screen.findByRole('navigation', { name: 'Main' })
  return within(navigation)
    .getAllByRole('link')
    .map((link) => link.textContent)
}

describe('what a session may see', () => {
  it('shows every section to an administrator', async () => {
    serveSession(signedIn())
    answer('get', '/me/applications', [])
    renderApp('/account/applications')
    expect(await menu()).toEqual([
      'Dashboard',
      'Users',
      'Applications',
      'Roles and permissions',
      'Access policies',
      'Security center',
      'Sessions',
      'Settings',
      'Developers',
      'My account',
    ])
  })

  it('reduces the menu for an ordinary member and starts at their applications', async () => {
    serveSession(signedIn([]))
    answer('get', '/me/applications', [])
    const { router } = renderApp('/')
    expect(await menu()).toEqual(['Developers', 'My account'])
    expect(router.state.location.pathname).toBe('/account/applications')
  })

  it('explains a page that needs a missing permission', async () => {
    serveSession(signedIn(['organization.read']))
    renderApp('/users')
    expect(await screen.findByText('You do not have access to this page')).toBeInTheDocument()
    expect(screen.getByText('users.read')).toBeInTheDocument()
  })

  it('offers only the operations that are permitted on a member', async () => {
    serveSession(signedIn(['users.read', 'users.update']))
    answer('get', '/users/user-2', member)
    const { user } = renderApp('/users/user-2')
    expect(await screen.findByRole('heading', { name: 'Grace Hopper' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Assign roles' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'More' }))
    expect(screen.getAllByRole('menuitem').map((item) => item.textContent)).toEqual([
      'Send password reset',
      'Require password change',
      'Reset second factors',
    ])
  })

  it('keeps people from suspending or removing themselves', async () => {
    serveSession(signedIn(everything.filter((key) => !/^(sessions|audit)/.test(key))))
    answer('get', '/users/user-1', { ...member, id: 'user-1', displayName: 'Ada Lovelace' })
    const { user } = renderApp('/users/user-1')
    await user.click(await screen.findByRole('button', { name: 'More' }))
    const items = screen.getAllByRole('menuitem').map((item) => item.textContent)
    expect(items).not.toContain('Suspend')
    expect(items).not.toContain('Remove from organization')
  })
})

describe('sensitive changes', () => {
  it('asks for confirmation, then for identity, and finishes without repeating the click', async () => {
    serveSession(signedIn(['users.read', 'users.update']))
    answer('get', '/users/user-2', member)
    answer('get', '/auth/step-up', { methods: ['PASSWORD'] })
    let confirmed = false
    let resets = 0
    answer('post', '/auth/step-up', () => {
      confirmed = true
      return new HttpResponse(null, { status: 204 })
    })
    answer('delete', '/users/user-2/mfa', () => {
      if (!confirmed) return problem(403, 'step_up_required', 'Confirm your identity to continue')
      resets += 1
      return new HttpResponse(null, { status: 204 })
    })
    const { user } = renderApp('/users/user-2')
    await user.click(await screen.findByRole('button', { name: 'More' }))
    await user.click(screen.getByRole('menuitem', { name: 'Reset second factors' }))
    await user.click(screen.getByRole('button', { name: 'Reset factors' }))
    const dialog = await screen.findByRole('dialog', { name: 'Confirm it is you' })
    await user.type(await within(dialog).findByLabelText('Password'), 'correct horse battery')
    await user.click(within(dialog).getByRole('button', { name: 'Confirm' }))
    expect(await screen.findByText('Second factors removed')).toBeInTheDocument()
    expect(resets).toBe(1)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('shows a new client secret exactly once', async () => {
    serveSession(signedIn(['applications.read', 'applications.manage']))
    const application = {
      id: 'app-1',
      name: 'Invoices',
      type: 'WEB',
      status: 'ACTIVE',
      assignmentRequired: false,
      requiredAssuranceLevel: 1,
      allowedAuthMethods: [],
      clientCount: 0,
      assignedMemberCount: 0,
      createdAt: new Date().toISOString(),
      updatedAt: new Date().toISOString(),
      version: 0,
    }
    let sent: Record<string, unknown> = {}
    answer('get', '/applications/app-1', application)
    answer('get', '/applications/app-1/clients', [])
    answer('post', '/applications/app-1/clients', async (request) => {
      sent = (await request.json()) as Record<string, unknown>
      return HttpResponse.json({
        client: { ...sent, id: 'c-1', clientId: 'client-1', grantTypes: [], status: 'ACTIVE' },
        clientSecret: 'only-shown-now',
      })
    })
    const { user } = renderApp('/applications/app-1/clients')
    await user.click(await screen.findByRole('button', { name: 'Create client' }))
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: 'Create client' }),
    )
    expect(await screen.findByText('Add at least one address')).toBeInTheDocument()
    const addresses = screen.getByRole('textbox', { name: 'Redirect addresses' })
    await user.type(addresses, 'https://*.example.com/callback{Enter}')
    expect(screen.getByText(/Wildcards are not allowed/)).toBeInTheDocument()
    await user.clear(addresses)
    await user.type(addresses, 'https://app.example.com/callback{Enter}')
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: 'Create client' }),
    )
    expect(await screen.findByText('only-shown-now')).toBeInTheDocument()
    expect(sent).toMatchObject({
      redirectUris: ['https://app.example.com/callback'],
      accessTokenTtlSeconds: 900,
    })
    await user.click(screen.getByRole('button', { name: 'I have saved it' }))
    expect(screen.queryByText('only-shown-now')).not.toBeInTheDocument()
  })
})
