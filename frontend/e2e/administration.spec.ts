import {
  Api,
  enterCredentials,
  expect,
  heading,
  mailedLink,
  Organization,
  PASSWORD,
  signIn,
  test,
} from './support'

test('people see and reach only what their role allows', async ({ page, organization }) => {
  const viewer = await organization.member('Vera Viewer', 'VIEWER')
  const member = await organization.member('Max Member')
  const navigation = page.getByRole('navigation', { name: 'Main' })

  await signIn(page, viewer.email)
  await navigation.getByRole('link', { name: 'Users' }).click()
  await page.getByRole('link', { name: 'Max Member' }).click()
  await expect(heading(page, 'Max Member')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Assign roles' })).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'More' })).toHaveCount(0)

  await page.getByRole('button', { name: 'Sign out' }).click()
  await enterCredentials(page, member.email)
  await expect(navigation.getByRole('link', { name: 'My account' })).toBeVisible()
  await expect(navigation.getByRole('link', { name: 'Users' })).toHaveCount(0)
  await page.goto('/users')
  await expect(heading(page, 'No access')).toBeVisible()

  // The interface only hides things. The server is what refuses.
  const api = await Api.open()
  await api.signIn(member.email)
  expect((await api.send('GET', '/users')).status()).toBe(403)
  await api.close()
})

test('suspending someone ends the session they are using', async ({
  page,
  browser,
  organization,
}) => {
  const member = await organization.member('Sasha Member', 'VIEWER')
  const theirs = await (await browser.newContext()).newPage()
  await signIn(theirs, member.email)
  await expect(heading(theirs, organization.name)).toBeVisible()

  await signIn(page, organization.owner.email)
  await expect(heading(page, organization.name)).toBeVisible()
  await page.goto(`/users/${member.id}`)
  await page.getByRole('button', { name: 'More' }).click()
  await page.getByRole('menuitem', { name: 'Suspend' }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Suspend' }).click()
  await expect(page.getByText('Member suspended')).toBeVisible()

  await theirs.goto('/users')
  await expect(heading(theirs, 'Sign in')).toBeVisible()
  await enterCredentials(theirs, member.email)
  await expect(theirs.getByRole('alert')).toBeVisible()

  await page.goto('/security/audit')
  await expect(page.getByRole('row', { name: /suspended/i }).first()).toContainText(member.email)
  await theirs.context().close()
})

test('organizations stay apart for someone who belongs to both', async ({ page, organization }) => {
  const other = await Organization.create()
  const stranger = await other.member('Robin Remote')
  const email = organization.owner.email
  await other.api.call('POST', '/invitations', { email, roleIds: [] })
  await page.goto(await mailedLink(email, 'invited you'))
  await expect(page.getByText('You already have an account')).toBeVisible()
  await page.getByRole('textbox', { name: 'Password' }).fill(PASSWORD)
  await page.getByRole('button', { name: 'Accept invitation' }).click()
  await expect(heading(page, `Welcome to ${other.name}`)).toBeVisible()

  await page.goto(`/login?organization=${organization.slug}`)
  await enterCredentials(page, email)
  await expect(heading(page, organization.name)).toBeVisible()
  await page.goto(`/users/${stranger.id}`)
  await expect(page.getByRole('heading', { name: 'Robin Remote' })).toHaveCount(0)
  await expect(page.getByRole('alert')).toBeVisible()

  await page.getByRole('button', { name: /Switch organization/ }).click()
  await page.getByRole('menuitem', { name: other.name }).click()
  await expect(page.getByRole('button', { name: `Organization: ${other.name}` })).toBeVisible()
  // An owner there, an ordinary member here.
  await expect(page.getByRole('link', { name: 'Users' })).toHaveCount(0)
  await other.api.close()
})

test('an access policy can be written and tried out before it matters', async ({
  page,
  organization,
}) => {
  const { api } = organization
  const { id } = await organization.member('Casey Contractor')
  await api.call('PUT', `/users/${id}`, { department: 'Vendors', attributes: {} })
  await api.call('POST', '/applications', {
    type: 'WEB',
    settings: {
      name: 'Ledger',
      assignmentRequired: false,
      requiredAssuranceLevel: 1,
      allowedAuthMethods: [],
    },
  })
  const tryAccess = async () => {
    await page.getByRole('link', { name: 'Test access' }).click()
    await page.getByLabel('Search members').fill('Casey')
    await page.getByRole('button', { name: /Casey Contractor/ }).click()
    await page.getByLabel('Application').selectOption({ label: 'Ledger' })
    await page.getByRole('button', { name: 'Test access' }).click()
  }

  await signIn(page, organization.owner.email)
  await page.getByRole('link', { name: 'Access policies' }).click()
  await tryAccess()
  await expect(page.getByText('Access allowed')).toBeVisible()

  await page.getByRole('link', { name: 'Policies', exact: true }).click()
  await page.getByRole('button', { name: 'Create policy' }).first().click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('Name').fill('No vendors in finance')
  await dialog.getByLabel('Application').selectOption({ label: 'Ledger' })
  await dialog.getByLabel('Attribute').selectOption({ label: 'Department' })
  await dialog.getByRole('button', { name: 'Create policy' }).click()
  await expect(dialog.getByRole('alert')).toBeVisible()
  await dialog.getByLabel('Value').fill('Vendors')
  await dialog.getByRole('button', { name: 'Create policy' }).click()
  await expect(page.getByRole('row', { name: /No vendors in finance/ })).toContainText('Deny')

  await tryAccess()
  await expect(page.getByText('Access denied')).toBeVisible()
  await expect(page.getByText('Decided by: No vendors in finance')).toBeVisible()
})
