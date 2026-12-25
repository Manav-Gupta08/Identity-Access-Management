import { type ChildProcess, execFileSync, spawn } from 'node:child_process'
import { createHmac, randomUUID } from 'node:crypto'
import { once } from 'node:events'
import { fileURLToPath } from 'node:url'
import {
  type APIRequestContext,
  type APIResponse,
  expect,
  type Page,
  request,
  test as base,
} from '@playwright/test'

const baseURL = process.env.E2E_URL ?? 'http://localhost:8080'
const mailbox = process.env.E2E_MAIL ?? 'http://localhost:5443'

export const PASSWORD = `quiet harbor ${randomUUID().slice(0, 8)}`

const suffix = () => randomUUID().slice(0, 8)

/** Calls the API the way the web application does: with its cookies and the CSRF token. */
export class Api {
  private constructor(private readonly context: APIRequestContext) {}

  static async open(): Promise<Api> {
    const api = new Api(await request.newContext({ baseURL }))
    await api.context.get('/api/v1/auth/session')
    return api
  }

  async send(method: string, path: string, data?: unknown): Promise<APIResponse> {
    const { cookies } = await this.context.storageState()
    const token = cookies.find((cookie) => cookie.name === 'XSRF-TOKEN')?.value ?? ''
    return this.context.fetch(`/api/v1${path}`, {
      method,
      headers: { 'X-XSRF-TOKEN': token },
      ...(data !== undefined && { data }),
    })
  }

  async call<T = unknown>(method: string, path: string, data?: unknown): Promise<T> {
    const response = await this.send(method, path, data)
    const text = await response.text()
    expect(response.ok(), `${method} ${path} answered ${response.status()}: ${text}`).toBe(true)
    return (text ? JSON.parse(text) : undefined) as T
  }

  signIn = (email: string) => this.call('POST', '/auth/login', { email, password: PASSWORD })
  close = () => this.context.dispose()
}

/** Follows the newest link sent to an address, once a message matching the subject has arrived. */
export async function mailedLink(address: string, subject = ''): Promise<string> {
  const query = encodeURIComponent(`to:"${address}" ${subject && `subject:"${subject}"`}`)
  let link: string | undefined
  await expect(async () => {
    const found = await (await fetch(`${mailbox}/api/v1/search?query=${query}&limit=1`)).json()
    const message = await (await fetch(`${mailbox}/api/v1/message/${found.messages[0].ID}`)).json()
    link = /https?:\/\/\S+/.exec(message.Text)?.[0]
    expect(link).toBeTruthy()
  }).toPass({ timeout: 15_000, intervals: [200] })
  return link!
}

const tokenIn = (link: string) => new URLSearchParams(new URL(link).hash.slice(1)).get('token')

export interface Person {
  id: string
  name: string
  email: string
}

/** An organization of its own for each test, so tests can run at the same time and change anything. */
export class Organization {
  readonly slug = `org-${suffix()}`
  readonly name = `Test ${this.slug}`
  readonly owner = { name: 'Olive Owner', email: `owner@${this.slug}.example` }

  private constructor(readonly api: Api) {}

  static async create(): Promise<Organization> {
    const organization = new Organization(await Api.open())
    const { api, owner, name, slug } = organization
    await api.call('POST', '/auth/register', {
      email: owner.email,
      displayName: owner.name,
      password: PASSWORD,
      organizationName: name,
      organizationSlug: slug,
    })
    await api.call('POST', '/auth/email/verify', { token: tokenIn(await mailedLink(owner.email)) })
    await api.signIn(owner.email)
    return organization
  }

  /** Adds an active member holding the given built-in or custom roles. */
  async member(name: string, ...roleKeys: string[]): Promise<Person> {
    const email = `${name.toLowerCase().replaceAll(' ', '.')}@${this.slug}.example`
    const roles = await this.api.call<{ id: string; key: string }[]>('GET', '/roles')
    const { id } = await this.api.call<{ id: string }>('POST', '/users', {
      email,
      displayName: name,
      attributes: {},
      roleIds: roles.filter((role) => roleKeys.includes(role.key)).map((role) => role.id),
    })
    const visitor = await Api.open()
    await visitor.call('POST', '/auth/password/reset', {
      token: tokenIn(await mailedLink(email)),
      password: PASSWORD,
    })
    await visitor.close()
    return { id, name, email }
  }

  async changePolicy(changes: Record<string, unknown>) {
    const policy = await this.api.call<Record<string, unknown>>('GET', '/security-policy')
    await this.api.call('PUT', '/security-policy', { ...policy, ...changes })
  }
}

/** Makes the last proof of identity old, as if the person had been signed in for a day. */
export function ageProofs(email: string) {
  const update = `UPDATE user_sessions SET reauthenticated_at = reauthenticated_at - interval '1 day'
    WHERE user_id = (SELECT id FROM users WHERE email = '${email}')`
  const result = execFileSync('psql', ['--no-psqlrc', '--command', update], { encoding: 'utf8' })
  expect(result.trim()).toMatch(/^UPDATE [1-9]/)
}

export async function signIn(page: Page, email: string, password = PASSWORD) {
  await page.goto('/login')
  await enterCredentials(page, email, password)
}

export async function enterCredentials(page: Page, email: string, password = PASSWORD) {
  await page.getByLabel('Email').fill(email)
  await page.getByRole('textbox', { name: 'Password' }).fill(password)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
}

export const heading = (page: Page, name: string | RegExp) =>
  page.getByRole('heading', { level: 1, name, exact: true })

const STEP_SECONDS = 30

/** What an authenticator app would show (RFC 6238), optionally some steps ahead. */
export function authenticatorCode(secret: string, stepsAhead = 0): string {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'
  const bits = [...secret].map((c) => alphabet.indexOf(c).toString(2).padStart(5, '0')).join('')
  const key = Buffer.from(bits.match(/.{8}/g)!.map((byte) => Number.parseInt(byte, 2)))
  const counter = Buffer.alloc(8)
  counter.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 1000 / STEP_SECONDS) + stepsAhead))
  const hash = createHmac('sha1', key).update(counter).digest()
  const offset = hash.at(-1)! & 0xf
  return String((hash.readUInt32BE(offset) & 0x7fffffff) % 1_000_000).padStart(6, '0')
}

/** Runs the example application against a client registered for it. */
export class DemoApplication {
  private constructor(
    readonly origin: string,
    private readonly process: ChildProcess,
  ) {}

  static async start(origin: string, clientId: string, clientSecret: string) {
    const server = fileURLToPath(new URL('../../examples/demo-client/server.mjs', import.meta.url))
    const child = spawn(process.execPath, [server], {
      env: {
        PATH: process.env.PATH,
        OIDC_ISSUER: baseURL,
        OIDC_CLIENT_ID: clientId,
        OIDC_CLIENT_SECRET: clientSecret,
        APP_ORIGIN: origin,
      },
      stdio: ['ignore', 'pipe', 'inherit'],
    })
    await Promise.race([
      once(child.stdout, 'data'),
      once(child, 'exit').then(() => {
        throw new Error('The example application did not start')
      }),
    ])
    return new DemoApplication(origin, child)
  }

  stop() {
    this.process.kill()
  }
}

export const test = base.extend<{ organization: Organization }>({
  // oxlint-disable-next-line no-empty-pattern
  organization: async ({}, provide) => {
    const organization = await Organization.create()
    await provide(organization)
    await organization.api.close()
  },
})
export { expect }
