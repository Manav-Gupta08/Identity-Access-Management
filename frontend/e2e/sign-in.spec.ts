import { randomUUID } from 'node:crypto'
import { enterCredentials, expect, heading, mailedLink, PASSWORD, signIn, test } from './support'

test('registering an organization leads from the form through the inbox to the dashboard', async ({
  page,
}) => {
  const slug = `studio-${randomUUID().slice(0, 8)}`
  const email = `ada@${slug}.example`
  await page.goto('/login')
  await page.getByRole('link', { name: 'Create an organization' }).click()
  await page.getByLabel('Organization name').fill(slug)
  await expect(page.getByLabel('Organization identifier')).toHaveValue(slug)
  await page.getByLabel('Your name').fill('Ada Martin')
  await page.getByLabel('Email').fill(email)
  const password = page.getByRole('textbox', { name: 'Password' })
  const submit = page.getByRole('button', { name: 'Create organization' })

  await password.fill('password1234')
  await submit.click()
  await expect(password).toHaveAttribute('aria-invalid', 'true')

  await password.fill(PASSWORD)
  await submit.click()
  await expect(heading(page, 'Check your inbox')).toBeVisible()

  await page.goto(await mailedLink(email))
  // The token leaves the address bar at once, so it is neither bookmarked nor shared by accident.
  await expect(page).toHaveURL('/verify-email')
  await page.getByRole('button', { name: 'Verify email' }).click()
  await page.getByRole('link', { name: 'Sign in' }).click()
  await enterCredentials(page, email)
  await expect(heading(page, slug)).toBeVisible()
  await expect(page.getByRole('link', { name: 'Settings' })).toBeVisible()
})

test('signing in returns to the page that was asked for', async ({ page, organization }) => {
  await page.goto('/roles')
  await expect(page).toHaveURL(/\/login\?continue=/)
  await enterCredentials(page, organization.owner.email, 'not the password')
  await expect(page.getByRole('alert')).toBeVisible()
  await enterCredentials(page, organization.owner.email)
  await expect(page).toHaveURL('/roles')

  await page.getByRole('link', { name: 'Sessions' }).click()
  await expect(heading(page, 'Sessions')).toBeVisible()
  await page.getByRole('complementary').getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL('/login')
  await expect(heading(page, 'Sign in')).toBeVisible()
  await page.goBack()
  await expect(heading(page, 'Sign in')).toBeVisible()
})

test('a forgotten password is replaced through the emailed link', async ({
  page,
  organization,
}) => {
  const { email } = organization.owner
  await page.goto('/login')
  await page.getByRole('link', { name: 'Forgot password?' }).click()
  await expect(heading(page, 'Reset your password')).toBeVisible()
  await page.getByLabel('Email').fill(email)
  await page.getByRole('button', { name: 'Send reset link' }).click()
  await expect(heading(page, 'Check your inbox')).toBeVisible()

  const link = await mailedLink(email, 'Reset your password')
  const replacement = `${PASSWORD} again`
  await page.goto(link)
  await page.getByRole('textbox', { name: 'New password' }).fill(replacement)
  await page.getByRole('button', { name: 'Change password' }).click()
  await expect(heading(page, 'Password changed')).toBeVisible()

  await signIn(page, email)
  await expect(page.getByRole('alert')).toBeVisible()
  await signIn(page, email, replacement)
  await expect(heading(page, organization.name)).toBeVisible()

  await page.goto(link)
  await page.getByRole('textbox', { name: 'New password' }).fill(`${PASSWORD} once more`)
  await page.getByRole('button', { name: 'Change password' }).click()
  await expect(page.getByRole('alert')).toBeVisible()
})

test('an invitation creates an account inside the organization', async ({ page, organization }) => {
  const email = `guest@${organization.slug}.example`
  await signIn(page, organization.owner.email)
  await page.getByRole('link', { name: 'Invite people' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('Email').fill(email)
  await dialog.getByRole('checkbox', { name: 'Viewer' }).check()
  await dialog.getByRole('button', { name: 'Send invitation' }).click()
  await expect(page.getByText(`Invitation sent to ${email}`)).toBeVisible()
  await expect(page.getByRole('cell', { name: email })).toBeVisible()

  await page.context().clearCookies()
  await page.goto(await mailedLink(email))
  await expect(heading(page, `Join ${organization.name}`)).toBeVisible()
  await page.getByLabel('Your name').fill('Gale Guest')
  await page.getByRole('textbox', { name: 'Password' }).fill(PASSWORD)
  await page.getByRole('button', { name: 'Accept invitation' }).click()
  await page.getByRole('link', { name: 'Sign in' }).click()
  await enterCredentials(page, email)
  await expect(heading(page, organization.name)).toBeVisible()
})

test('an account moves to another address once the link sent there is followed', async ({
  page,
  organization,
}) => {
  const next = `new-${organization.owner.email}`
  await signIn(page, organization.owner.email)
  await expect(heading(page, organization.name)).toBeVisible()
  await page.goto('/account')
  await page.getByLabel('New email address').fill(next)
  await page.getByRole('button', { name: 'Change address' }).click()
  await expect(page.getByText('Check your inbox')).toBeVisible()

  await page.goto(await mailedLink(next))
  await page.getByRole('button', { name: 'Use this address' }).click()
  await expect(heading(page, 'Email address changed')).toBeVisible()
  await page.goto('/account')
  await expect(page.getByText(`You sign in as ${next}.`)).toBeVisible()
})
