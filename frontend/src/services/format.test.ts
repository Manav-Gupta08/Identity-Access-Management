import { describe, expect, it } from 'vitest'
import { humanize, minutes, plural, relative } from './format'

const now = Date.now()
const ago = (seconds: number) => new Date(now - seconds * 1000).toISOString()

describe('formatting', () => {
  it('describes how long ago something happened', () => {
    expect(relative(ago(20), now)).toBe('just now')
    expect(relative(ago(5 * 60), now)).toBe('5 minutes ago')
    expect(relative(ago(26 * 3600), now)).toBe('yesterday')
    expect(relative(ago(-3 * 86_400), now)).toBe('in 3 days')
  })

  it('turns codes into words', () => {
    expect(humanize('LOGIN_AFTER_FAILURES')).toBe('Login after failures')
    expect(humanize('wrong_password')).toBe('Wrong password')
  })

  it('counts with the right noun', () => {
    expect(plural(1, 'member')).toBe('1 member')
    expect(plural(0, 'member')).toBe('0 members')
    expect(minutes(15)).toBe('15 minutes')
    expect(minutes(60)).toBe('1 hour')
    expect(minutes(2880)).toBe('2 days')
  })
})
