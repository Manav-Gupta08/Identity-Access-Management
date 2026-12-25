import { describe, expect, it } from 'vitest'
import { guide } from './snippets'

const context = {
  issuer: 'https://id.example.com',
  secretInBody: false,
  clientId: 'client-1',
  redirectUri: 'https://app.example.com/callback',
  scopes: 'openid profile',
  audience: 'https://api.example.com',
}
const code = (...args: Parameters<typeof guide>) =>
  guide(...args)
    .map((step) => step.code)
    .join('\n')

describe('guide', () => {
  it('sends the secret the way the client is registered to', () => {
    expect(code('WEB', context)).toContain('client.ClientSecretBasic(')
    expect(code('WEB', context)).toContain('client_secret_basic')
    expect(code('WEB', { ...context, secretInBody: true })).toContain('client.ClientSecretPost(')
    expect(code('MACHINE', context)).toContain('--user')
    expect(code('MACHINE', { ...context, secretInBody: true })).not.toContain('--user')
  })

  it('never puts a secret into an application its users can read', () => {
    for (const type of ['SPA', 'NATIVE'] as const) {
      expect(code(type, context)).not.toMatch(/OIDC_CLIENT_SECRET/)
    }
  })

  it('allows plain http only when the provider runs locally without https', () => {
    expect(code('WEB', context)).not.toContain('allowInsecureRequests')
    expect(code('WEB', { ...context, issuer: 'http://localhost:8080' })).toContain(
      'allowInsecureRequests',
    )
  })
})
