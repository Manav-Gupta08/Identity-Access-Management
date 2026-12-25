import type { Page } from '@playwright/test'
import {
  DemoApplication,
  enterCredentials,
  expect,
  heading,
  type Organization,
  signIn,
  test,
} from './support'

const ORIGIN = 'http://localhost:4173'

// The example application listens on one port, so these run one after another.
test.describe.configure({ mode: 'serial' })

/** Registers the example application through the console, as its developer would. */
async function registerThroughConsole(page: Page, organization: Organization) {
  await signIn(page, organization.owner.email)
  await page.getByRole('link', { name: 'Register application' }).click()
  const form = page.getByRole('dialog')
  await form.getByRole('button', { name: /^Web application/ }).click()
  await form.getByLabel('Name', { exact: true }).fill('Invoices')
  await form.getByRole('button', { name: 'Register' }).click()
  await expect(heading(page, 'Invoices')).toBeVisible()

  await page.getByRole('link', { name: 'Clients' }).click()
  await page.getByRole('button', { name: 'Create client' }).first().click()
  const client = page.getByRole('dialog')
  await client.getByLabel('Name', { exact: true }).fill('Test client')
  const list = async (label: string | RegExp, value: string) => {
    await client.getByRole('textbox', { name: label }).fill(value)
    await client.getByRole('textbox', { name: label }).press('Enter')
  }
  await list('Redirect addresses', `${ORIGIN}/callback`)
  await list(/^Addresses after sign-out/, `${ORIGIN}/`)
  await list('Scopes', 'profile email roles offline_access')
  await client.getByLabel('Ask members for consent').check()
  await client.getByRole('button', { name: 'Create client' }).click()

  const saved = page.getByRole('dialog', { name: 'Save the client secret' })
  await expect(saved.locator('code')).toHaveCount(2)
  const [clientId, secret] = await saved.locator('code').allTextContents()
  return { applicationId: new URL(page.url()).pathname.split('/')[2]!, clientId, secret }
}

let demo: DemoApplication | undefined
test.afterEach(() => demo?.stop())

test('an application signs people in, respects their permissions and signs them out', async ({
  page,
  browser,
  organization,
}) => {
  const { api } = organization
  const { applicationId, clientId, secret } = await registerThroughConsole(page, organization)
  for (const key of ['invoices.read', 'invoices.approve']) {
    await api.call('POST', `/applications/${applicationId}/permissions`, { key, description: key })
  }
  const role = (key: string, permissions: string[]) =>
    api.call<{ id: string }>('POST', '/roles', { key, name: key, permissions, applicationId })
  const reader = await role('READER', ['invoices.read'])
  const approver = await role('APPROVER', ['invoices.read', 'invoices.approve'])
  const member = await organization.member('Emil Employee')
  const assign = (id: string) => api.call('PUT', `/users/${member.id}/roles`, { roleIds: [id] })
  await assign(reader.id)
  demo = await DemoApplication.start(ORIGIN, clientId!, secret!)

  const theirs = await (await browser.newContext()).newPage()
  await theirs.goto(ORIGIN)
  await theirs.getByRole('link', { name: 'Sign in with your work account' }).click()
  await enterCredentials(theirs, member.email)
  await expect(heading(theirs, 'Invoices wants to access your account')).toBeVisible()
  await theirs.getByRole('button', { name: 'Allow' }).click()
  await expect(heading(theirs, 'Hello, Emil Employee')).toBeVisible()
  await expect(theirs.getByText('Your role can view invoices but not approve them.')).toBeVisible()

  // A new role reaches the application with the next refresh.
  await assign(approver.id)
  await theirs.getByRole('button', { name: 'Refresh access' }).click()
  await theirs.getByRole('button', { name: 'Approve all' }).click()
  await expect(theirs.getByText('All invoices are approved.')).toBeVisible()

  // Signed in here and consent given: the second time asks for nothing.
  await theirs.context().clearCookies({ name: 'demo_session' })
  await theirs.goto(`${ORIGIN}/login`)
  await expect(heading(theirs, 'Hello, Emil Employee')).toBeVisible()

  await theirs.getByRole('button', { name: 'Sign out' }).click()
  await expect(theirs).toHaveURL(`${ORIGIN}/`)
  await expect(theirs.getByRole('link', { name: /Sign in/ })).toBeVisible()
  await theirs.goto('/account')
  await expect(heading(theirs, 'Sign in')).toBeVisible()
  await theirs.context().close()
})

test('access that ends at the provider ends in the application', async ({
  page,
  browser,
  organization,
}) => {
  const { clientId, secret } = await registerThroughConsole(page, organization)
  const member = await organization.member('Emil Employee')
  demo = await DemoApplication.start(ORIGIN, clientId!, secret!)
  const theirs = await (await browser.newContext()).newPage()

  await theirs.goto(`${ORIGIN}/login`)
  await enterCredentials(theirs, member.email)
  await theirs.getByRole('button', { name: 'Decline' }).click()
  await expect(theirs).toHaveURL(new RegExp(`^${ORIGIN}/callback\\?error=access_denied`))
  await theirs.goto(`${ORIGIN}/login`)
  await theirs.getByRole('button', { name: 'Allow' }).click()
  await expect(heading(theirs, 'Hello, Emil Employee')).toBeVisible()

  await organization.api.call('POST', `/users/${member.id}/suspend`)
  await theirs.getByRole('button', { name: 'Refresh access' }).click()
  await theirs.goto(ORIGIN)
  await expect(theirs.getByRole('link', { name: /Sign in/ })).toBeVisible()
  await theirs.context().close()
})
