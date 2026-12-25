import { AxeBuilder } from '@axe-core/playwright'
import { expect, heading, signIn, test } from './support'

const pages: [path: string, title: string | RegExp][] = [
  ['/', /^Test/],
  ['/users', 'Users'],
  ['/applications', 'Applications'],
  ['/roles', 'Roles and permissions'],
  ['/policies', 'Access policies'],
  ['/security', 'Security center'],
  ['/security/audit', 'Security center'],
  ['/sessions', 'Sessions'],
  ['/settings/security', 'Settings'],
  ['/developers', 'Developers'],
  ['/developers/api', 'Developers'],
  ['/account/security', 'My account'],
]

for (const theme of ['dark', 'light']) {
  test(`every screen passes the automated accessibility rules in the ${theme} theme`, async ({
    page,
    organization,
  }) => {
    test.slow()
    await page.addInitScript((value) => localStorage.setItem('theme', value), theme)
    await page.emulateMedia({ reducedMotion: 'reduce' })
    const check = async (name: string) => {
      const { violations } = await new AxeBuilder({ page }).analyze()
      const found = violations.map(({ id, nodes }) => `${id}: ${nodes[0]?.html}`)
      expect.soft(found, name).toEqual([])
    }
    await page.goto('/login')
    await expect(heading(page, 'Sign in')).toBeVisible()
    await check('/login')
    await signIn(page, organization.owner.email)
    await expect(heading(page, organization.name)).toBeVisible()
    for (const [path, title] of pages) {
      await page.goto(path)
      await expect(heading(page, title)).toBeVisible()
      await page.waitForLoadState('networkidle')
      await check(path)
    }
  })
}

test('small screens never scroll sideways', async ({ page, organization }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  await signIn(page, organization.owner.email)
  await expect(heading(page, organization.name)).toBeVisible()
  for (const [path] of pages) {
    await page.goto(path)
    await page.waitForLoadState('networkidle')
    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
    )
    expect.soft(overflow, path).toBe(0)
  }
  await page.getByRole('button', { name: 'Open navigation' }).click()
  await page
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Applications' })
    .click()
  await expect(heading(page, 'Applications')).toBeVisible()
})
