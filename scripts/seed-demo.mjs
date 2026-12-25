#!/usr/bin/env node
// Fills a running local installation with a demo organization, using only the public API and the
// links the platform sends by email. Nothing is written to the database directly.
import { randomBytes } from 'node:crypto'
import { parseArgs } from 'node:util'

const { values: options } = parseArgs({
  options: {
    url: { type: 'string', default: 'http://localhost:8080' },
    mail: { type: 'string', default: 'http://localhost:8025' },
    slug: { type: 'string', default: 'northwind' },
    json: { type: 'boolean', default: false },
  },
})
const api = `${options.url}/api/v1`
const domain = `${options.slug}.example`
const password = process.env.DEMO_PASSWORD ?? `demo-${randomBytes(9).toString('base64url')}`
const log = options.json ? () => {} : console.log
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

class Refused extends Error {
  constructor(request, status, problem) {
    super(`${request} answered ${status}: ${JSON.stringify(problem)}`)
    this.problem = problem
  }
}

/** A minimal browser: keeps cookies, echoes the CSRF token and waits when asked to slow down. */
class Browser {
  constructor(agent) {
    this.cookies = new Map()
    this.agent = agent
  }

  async send(method, path, body) {
    if (method !== 'GET' && !this.cookies.has('XSRF-TOKEN')) await this.send('GET', '/auth/session')
    const response = await fetch(api + path, {
      method,
      headers: {
        ...(body && { 'Content-Type': 'application/json' }),
        ...(this.agent && { 'User-Agent': this.agent }),
        Cookie: [...this.cookies].map(([name, value]) => `${name}=${value}`).join('; '),
        'X-XSRF-TOKEN': this.cookies.get('XSRF-TOKEN') ?? '',
      },
      body: body && JSON.stringify(body),
    })
    for (const header of response.headers.getSetCookie()) {
      const [, name, value] = /^([^=]+)=([^;]*)/.exec(header)
      if (value) this.cookies.set(name, value)
      else this.cookies.delete(name)
    }
    const text = await response.text()
    const result = text ? JSON.parse(text) : undefined
    if (response.status === 429) {
      log(`  waiting ${result.retryAfterSeconds}s for a rate limit`)
      await sleep((result.retryAfterSeconds + 1) * 1000)
      return this.send(method, path, body)
    }
    if (!response.ok) throw new Refused(`${method} ${path}`, response.status, result)
    return result
  }

  get = (path) => this.send('GET', path)
  post = (path, body) => this.send('POST', path, body)
  put = (path, body) => this.send('PUT', path, body)

  signIn = (email, secret = password) => this.post('/auth/login', { email, password: secret })
}

/** Reads the one-time token from the newest message to an address. */
async function tokenFor(address) {
  const query = encodeURIComponent(`to:"${address}"`)
  for (let attempt = 0; attempt < 40; attempt++) {
    const { messages } = await (await fetch(`${options.mail}/api/v1/search?query=${query}&limit=1`)).json()
    if (messages.length > 0) {
      const { Text: text } = await (await fetch(`${options.mail}/api/v1/message/${messages[0].ID}`)).json()
      const token = /#token=([\w-]+)/.exec(text)?.[1]
      if (token) return token
    }
    await sleep(250)
  }
  throw new Error(`No message for ${address} arrived in ${options.mail}`)
}

const people = [
  ['Tomas Lindqvist', 'IT administrator', 'IT', ['ADMIN']],
  ['Priya Raman', 'Security engineer', 'Security', ['SECURITY_ANALYST']],
  ['Elena Petrova', 'Finance lead', 'Finance', [], 'ACCOUNTANT'],
  ['Marcus Webb', 'Accountant', 'Finance', [], 'VIEWER'],
  ['Aiko Tanaka', 'Product designer', 'Design', []],
  ['Samuel Okafor', 'Support specialist', 'Support', ['HELP_DESK']],
  ['Ingrid Solberg', 'Backend engineer', 'Engineering', []],
  ['Diego Fuentes', 'Contractor', 'Engineering', []],
]
const addressOf = (name) => `${name.toLowerCase().replaceAll(' ', '.')}@${domain}`
const agents = [
  'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36',
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0',
  'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1',
]

async function main() {
  const owner = { name: 'Nora Winters', email: `nora.winters@${domain}` }
  const browser = new Browser(agents[0])

  log(`Creating the organization "${options.slug}"`)
  try {
    await browser.get(`/auth/organizations/${options.slug}`)
    throw new Error(`"${options.slug}" already exists. Pass --slug to create another one.`)
  } catch (error) {
    if (error.problem?.code !== 'not_found') throw error
  }
  await browser.post('/auth/register', {
    email: owner.email,
    displayName: owner.name,
    password,
    organizationName: 'Northwind Labs',
    organizationSlug: options.slug,
  })
  await browser.post('/auth/email/verify', { token: await tokenFor(owner.email) })
  await browser.signIn(owner.email)
  await browser.post('/auth/step-up', { method: 'PASSWORD', value: password })

  log('Registering applications')
  const register = (type, settings) =>
    browser.post('/applications', {
      type,
      settings: { assignmentRequired: false, requiredAssuranceLevel: 1, allowedAuthMethods: [], ...settings },
    })
  const client = (application, settings) =>
    browser.post(`/applications/${application.id}/clients`, {
      authMethod: 'client_secret_basic',
      redirectUris: [],
      postLogoutRedirectUris: [],
      requireConsent: false,
      accessTokenTtlSeconds: 900,
      refreshTokenTtlSeconds: 1_209_600,
      ...settings,
    })
  const invoices = await register('WEB', {
    name: 'Invoices',
    description: 'Create, review and approve customer invoices',
    launchUrl: 'http://localhost:4000',
  })
  const wiki = await register('SPA', {
    name: 'Team wiki',
    description: 'Shared notes and handbooks',
    launchUrl: 'https://wiki.northwind.example',
  })
  const payroll = await register('WEB', {
    name: 'Payroll',
    description: 'Salaries and payslips',
    launchUrl: 'https://payroll.northwind.example',
    assignmentRequired: true,
    requiredAssuranceLevel: 2,
  })
  const sync = await register('MACHINE', {
    name: 'Directory sync',
    description: 'Copies members to the HR system every night',
  })
  const issued = await client(invoices, {
    name: 'Local development',
    scopes: ['openid', 'profile', 'email', 'roles', 'offline_access'],
    redirectUris: ['http://localhost:4000/callback'],
    postLogoutRedirectUris: ['http://localhost:4000/'],
    requireConsent: true,
  })
  await client(wiki, {
    name: 'Production',
    authMethod: 'none',
    scopes: ['openid', 'profile'],
    redirectUris: ['https://wiki.northwind.example/callback'],
  })
  await client(payroll, {
    name: 'Production',
    scopes: ['openid', 'profile', 'roles'],
    redirectUris: ['https://payroll.northwind.example/callback'],
  })
  await client(sync, { name: 'Nightly job', scopes: ['users.read'] })

  log('Defining permissions, roles and policies')
  for (const [key, description] of [
    ['invoices.read', 'View invoices'],
    ['invoices.create', 'Create and edit invoices'],
    ['invoices.approve', 'Approve invoices for sending'],
  ]) {
    await browser.post(`/applications/${invoices.id}/permissions`, { key, description })
  }
  const role = (key, name, description, permissions, applicationId) =>
    browser.post('/roles', { key, name, description, permissions, applicationId })
  await role('VIEWER', 'Viewer', 'Reads invoices', ['invoices.read'], invoices.id)
  await role(
    'ACCOUNTANT',
    'Accountant',
    'Creates and approves invoices',
    ['invoices.read', 'invoices.create', 'invoices.approve'],
    invoices.id,
  )
  await role('HELP_DESK', 'Help desk', 'Helps members who cannot sign in', [
    'organization.read',
    'users.read',
    'users.update',
    'sessions.read',
  ])
  const policy = (name, description, effect, applicationId, conditions, enabled = true) =>
    browser.post('/access-policies', {
      name,
      description,
      effect,
      applicationId,
      actions: ['application.access'],
      conditions,
      enabled,
    })
  await policy('Finance only', 'Payroll is limited to the finance department', 'ALLOW', payroll.id, {
    all: [{ attribute: 'user.department', operator: 'EQUALS', value: 'Finance' }],
  })
  await policy('No contractors in invoices', 'Contractors work without financial data', 'DENY', invoices.id, {
    any: [{ attribute: 'user.job_title', operator: 'EQUALS', value: 'Contractor' }],
  })
  await policy(
    'Office network',
    'Prepared for the office move; not enforced yet',
    'DENY',
    undefined,
    { not: { attribute: 'environment.ip', operator: 'IP_IN_RANGE', value: ['198.51.100.0/24'] } },
    false,
  )

  log('Adding members')
  const organizationRoles = new Map((await browser.get('/roles')).map((entry) => [entry.key, entry.id]))
  const invoiceRoles = new Map(
    (await browser.get(`/roles?applicationId=${invoices.id}`)).map((entry) => [entry.key, entry.id]),
  )
  for (const [name, jobTitle, department, roles, invoiceRole] of people) {
    await browser.post('/users', {
      email: addressOf(name),
      displayName: name,
      jobTitle,
      department,
      attributes: { location: department === 'Finance' ? 'Oslo' : 'Remote' },
      roleIds: [...roles.map((key) => organizationRoles.get(key)), invoiceRoles.get(invoiceRole)].filter(Boolean),
    })
  }
  await browser.post('/invitations', { email: `lena.brandt@${domain}`, roleIds: [] })
  await browser.post('/invitations', { email: `omar.haddad@${domain}`, roleIds: [] })

  log('Activating accounts and signing people in')
  for (const [index, [name]] of people.slice(0, 7).entries()) {
    const member = new Browser(agents[index % agents.length])
    await member.post('/auth/password/reset', { token: await tokenFor(addressOf(name)), password })
    await member.signIn(addressOf(name))
  }
  for (const [name, attempts] of [['Marcus Webb', 2], ['Aiko Tanaka', 5]]) {
    const visitor = new Browser(agents[1])
    for (let attempt = 0; attempt < attempts; attempt++) {
      await visitor.signIn(addressOf(name), 'not-the-password').catch((error) => {
        if (!error.problem) throw error
      })
    }
  }

  if (options.json) {
    console.log(
      JSON.stringify({
        owner: owner.email,
        password,
        slug: options.slug,
        clientId: issued.client.clientId,
        clientSecret: issued.clientSecret,
      }),
    )
    return
  }
  console.log(`
Done. Everyone uses the password ${password}

  Owner           ${owner.email}
  Administrator   ${addressOf('Tomas Lindqvist')}
  Accountant      ${addressOf('Elena Petrova')}

  Console         ${options.url}
  Mail            ${options.mail}

Start the demo application with:

  cd examples/demo-client && npm ci
  OIDC_ISSUER=${options.url} OIDC_CLIENT_ID=${issued.client.clientId} \\
    OIDC_CLIENT_SECRET=${issued.clientSecret} npm start
`)
}

main().catch((error) => {
  console.error(error.message)
  process.exitCode = 1
})
