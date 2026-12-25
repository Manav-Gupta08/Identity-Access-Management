import { describe, expect, it } from 'vitest'
import { safeContinue, servedByBackend } from './session'

describe('safeContinue', () => {
  it.each([
    ['/users?page=2#top', '/users?page=2#top'],
    [
      '/oauth2/authorize?client_id=a&scope=openid%20email',
      '/oauth2/authorize?client_id=a&scope=openid%20email',
    ],
    [null, '/'],
    ['', '/'],
  ])('keeps addresses on this site: %s', (target, expected) => {
    expect(safeContinue(target)).toBe(expected)
  })

  it.each([
    'https://evil.example/login',
    '//evil.example',
    '/\\evil.example',
    '\\\\evil.example',
    'javascript:alert(1)',
    'users',
  ])('refuses to leave this site: %s', (target) => {
    expect(safeContinue(target)).toBe('/')
  })
})

describe('servedByBackend', () => {
  it('recognizes addresses the application itself cannot show', () => {
    expect(servedByBackend('/oauth2/authorize?x=1')).toBe(true)
    expect(servedByBackend('/users')).toBe(false)
    expect(servedByBackend('/oauth2-guide')).toBe(false)
  })
})
