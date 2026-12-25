#!/usr/bin/env node
// Measures response times of the busiest requests against a running installation.
//   node scripts/load-test.mjs --email owner@… [--concurrency 16] [--seconds 6]
// Reads the password from LOAD_PASSWORD. Sign-in and token requests are left out: their rate limits
// would be measured instead of their speed.
import { Agent, request as httpRequest } from 'node:http'
import { parseArgs } from 'node:util'

const { values: options } = parseArgs({
  options: {
    url: { type: 'string', default: 'http://localhost:8080' },
    email: { type: 'string' },
    concurrency: { type: 'string', default: '16' },
    seconds: { type: 'string', default: '6' },
  },
})
const concurrency = Number(options.concurrency)
const duration = Number(options.seconds) * 1000
const password = process.env.LOAD_PASSWORD
if (!options.email || !password) {
  console.error('Pass --email and set LOAD_PASSWORD.')
  process.exit(1)
}

const agent = new Agent({ keepAlive: true, maxSockets: concurrency })
const base = new URL(options.url)

function send(method, path, { headers = {}, body } = {}) {
  return new Promise((resolve, reject) => {
    const outgoing = httpRequest(
      { agent, host: base.hostname, port: base.port || 80, method, path, headers },
      (response) => {
        const chunks = []
        response.on('data', (chunk) => chunks.push(chunk))
        response.on('end', () =>
          resolve({ status: response.statusCode, headers: response.headers, body: Buffer.concat(chunks).toString() }),
        )
      },
    )
    outgoing.on('error', reject)
    outgoing.end(body)
  })
}

const jar = new Map()
function remember({ headers }) {
  for (const line of headers['set-cookie'] ?? []) {
    const [, name, value] = /^([^=]+)=([^;]*)/.exec(line)
    jar.set(name, value)
  }
}
remember(await send('GET', '/api/v1/auth/session'))
const cookies = () => [...jar].map(([name, value]) => `${name}=${value}`).join('; ')
const signedIn = await send('POST', '/api/v1/auth/login', {
  headers: { 'Content-Type': 'application/json', Cookie: cookies(), 'X-XSRF-TOKEN': jar.get('XSRF-TOKEN') },
  body: JSON.stringify({ email: options.email, password }),
})
remember(signedIn)
if (signedIn.status !== 200) throw new Error(`Signing in answered ${signedIn.status}: ${signedIn.body}`)
const session = { headers: { Cookie: cookies() } }

const scenarios = {
  'Session check': () => send('GET', '/api/v1/auth/session', session),
  'User directory, first page': () => send('GET', '/api/v1/users?size=25&sort=name', session),
  'User directory, search': () => send('GET', '/api/v1/users?size=25&search=person19', session),
  'Audit log, newest events': () => send('GET', '/api/v1/audit-events?size=50', session),
  Dashboard: () => send('GET', '/api/v1/dashboard', session),
  'Signing keys': () => send('GET', '/oauth2/jwks'),
}

const at = (sorted, share) => sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * share))]
console.log(`${concurrency} connections, ${options.seconds} seconds each\n`)
console.log('| Request | Per second | Median | 95th | 99th | Failed |')
console.log('| --- | ---: | ---: | ---: | ---: | ---: |')
for (const [name, run] of Object.entries(scenarios)) {
  // The first requests fill caches and let the JVM compile the path. They are not counted.
  await Promise.all(Array.from({ length: 200 }, run))
  const times = []
  let failed = 0
  const end = performance.now() + duration
  await Promise.all(
    Array.from({ length: concurrency }, async () => {
      while (performance.now() < end) {
        const started = performance.now()
        const { status } = await run()
        if (status === 200) times.push(performance.now() - started)
        else failed++
      }
    }),
  )
  times.sort((a, b) => a - b)
  const ms = (share) => (times.length ? `${at(times, share).toFixed(1)} ms` : '-')
  console.log(
    `| ${name} | ${Math.round(times.length / (duration / 1000))} | ${ms(0.5)} | ${ms(0.95)} | ${ms(0.99)} | ${failed} |`,
  )
}
agent.destroy()
