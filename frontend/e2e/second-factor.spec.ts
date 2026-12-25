import type { Page } from '@playwright/test'
import {
  authenticatorCode,
  enterCredentials,
  expect,
  heading,
  PASSWORD,
  signIn,
  test,
} from './support'

/** Gives the browser a platform authenticator that approves every request. */
async function installAuthenticator(page: Page) {
  const devtools = await page.context().newCDPSession(page)
  await devtools.send('WebAuthn.enable')
  await devtools.send('WebAuthn.addVirtualAuthenticator', {
    options: {
      protocol: 'ctap2',
      transport: 'internal',
      hasResidentKey: true,
      hasUserVerification: true,
      isUserVerified: true,
    },
  })
}

async function addAuthenticatorApp(page: Page) {
  await page.getByRole('button', { name: 'Set up' }).click()
  const dialog = page.getByRole('dialog', { name: 'Set up an authenticator app' })
  await expect(dialog.getByRole('img', { name: /QR code/ })).toBeVisible()
  const secret = (await dialog.locator('code').textContent())!
  await dialog.getByLabel('Code from the app').fill(authenticatorCode(secret))
  await dialog.getByRole('button', { name: 'Finish set-up' }).click()
  const saved = page.getByRole('dialog', { name: 'Save your recovery codes' })
  const codes = (await saved.locator('pre').textContent())!.trim().split(/\s+/)
  await saved.getByRole('button', { name: 'I have saved them' }).click()
  return { secret, codes }
}

const signOut = (page: Page) => page.getByRole('button', { name: 'Sign out' }).click()

test('an authenticator app protects the next sign-in, with recovery codes as a way back', async ({
  page,
  organization,
}) => {
  const { email } = organization.owner
  await signIn(page, email)
  await expect(heading(page, organization.name)).toBeVisible()
  await page.goto('/account/security')
  const { secret, codes } = await addAuthenticatorApp(page)
  await expect(page.getByText('Your account needs more than a password')).toBeVisible()
  expect(codes.length).toBeGreaterThanOrEqual(8)

  await signOut(page)
  await enterCredentials(page, email)
  await expect(heading(page, 'Confirm it is you')).toBeVisible()
  await page.getByLabel('Authenticator code').fill('000000')
  await page.getByRole('button', { name: 'Continue' }).click()
  await expect(page.getByRole('alert')).toBeVisible()
  // The code used for the set-up cannot be used twice, so this takes the next one.
  await page.getByLabel('Authenticator code').fill(authenticatorCode(secret, 1))
  await page.getByRole('button', { name: 'Continue' }).click()
  await expect(heading(page, organization.name)).toBeVisible()

  const withRecoveryCode = async () => {
    await signOut(page)
    await enterCredentials(page, email)
    await page.getByRole('button', { name: 'Use a recovery code' }).click()
    await page.getByLabel('Recovery code').fill(codes[0]!)
    await page.getByRole('button', { name: 'Continue' }).click()
  }
  await withRecoveryCode()
  await expect(heading(page, organization.name)).toBeVisible()
  await withRecoveryCode()
  await expect(page.getByRole('alert')).toBeVisible()
})

test('a passkey signs in without a password', async ({ page, organization }) => {
  await installAuthenticator(page)
  await signIn(page, organization.owner.email)
  await expect(heading(page, organization.name)).toBeVisible()
  await page.goto('/account/security')
  await page.getByRole('button', { name: 'Add passkey' }).click()
  const dialog = page.getByRole('dialog', { name: 'Add a passkey' })
  await dialog.getByLabel('Name').fill('Test device')
  await dialog.getByRole('button', { name: 'Continue' }).click()
  await page.getByRole('button', { name: 'I have saved them' }).click()
  await expect(page.getByText('Test device', { exact: true })).toBeVisible()

  await signOut(page)
  await page.getByRole('button', { name: 'Sign in with a passkey' }).click()
  await expect(heading(page, organization.name)).toBeVisible()
  await page.goto('/account/sessions')
  await expect(page.getByRole('row', { name: /This session/ })).toContainText('Passkey')
})

test('a required second factor is set up before anything else opens', async ({
  page,
  organization,
}) => {
  const member = await organization.member('Morgan Member', 'VIEWER')
  await organization.changePolicy({ mfaRequirement: 'EVERYONE' })
  await page.goto('/users')
  await enterCredentials(page, member.email)
  await expect(page.getByText('Set up a second factor')).toBeVisible()
  await page.goto('/users')
  await expect(page).toHaveURL(/\/account\/security/)
  await addAuthenticatorApp(page)
  await page.goto('/users')
  await expect(heading(page, 'Users')).toBeVisible()
})

test('a sensitive change asks for the password again once the last proof is old', async ({
  page,
  organization,
}) => {
  test.setTimeout(120_000)
  const member = await organization.member('Morgan Member')
  // The shortest window an organization can choose. Only real time makes a proof old.
  await organization.changePolicy({ stepUpWindowMinutes: 1 })
  await signIn(page, organization.owner.email)
  await expect(heading(page, organization.name)).toBeVisible()
  await page.goto(`/users/${member.id}`)
  await page.waitForTimeout(61_000)

  await page.getByRole('button', { name: 'Assign roles' }).click()
  await page.getByRole('checkbox', { name: 'Administrator' }).check()
  await page.getByRole('button', { name: 'Save roles' }).click()
  const proof = page.getByRole('dialog', { name: 'Confirm it is you' })
  await proof.getByRole('textbox', { name: 'Password' }).fill('not the password')
  await proof.getByRole('button', { name: 'Confirm' }).click()
  await expect(proof.getByRole('alert')).toBeVisible()
  await proof.getByRole('textbox', { name: 'Password' }).fill(PASSWORD)
  await proof.getByRole('button', { name: 'Confirm' }).click()
  await expect(page.getByText('Roles of Morgan Member updated')).toBeVisible()
})
