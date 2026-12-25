import { describe as group, expect, it } from 'vitest'
import { describe, fromConditions, ruleProblem, toConditions } from './conditions'

group('policy conditions', () => {
  it('turns typed values into what each operator expects', () => {
    expect(
      toConditions({
        match: 'all',
        rules: [
          { attribute: 'user.department', operator: 'IN', value: 'Finance, Legal ,' },
          { attribute: 'environment.assurance_level', operator: 'AT_LEAST', value: '2' },
          { attribute: 'user.job_title', operator: 'EQUALS', value: ' Lead ' },
        ],
      }),
    ).toEqual({
      all: [
        { attribute: 'user.department', operator: 'IN', value: ['Finance', 'Legal'] },
        { attribute: 'environment.assurance_level', operator: 'AT_LEAST', value: 2 },
        { attribute: 'user.job_title', operator: 'EQUALS', value: 'Lead' },
      ],
    })
  })

  it('reads back what it wrote', () => {
    const rules = {
      match: 'any' as const,
      rules: [
        { attribute: 'environment.time', operator: 'TIME_BETWEEN', value: '09:00, 17:00' },
        { attribute: 'user.email_domain', operator: 'EQUALS', value: 'acme.test' },
      ],
    }
    expect(fromConditions(toConditions(rules))).toEqual(rules)
  })

  it('leaves nested conditions to the JSON editor', () => {
    const comparison = { attribute: 'user.department', operator: 'EQUALS', value: 'Finance' }
    expect(fromConditions({ not: comparison })).toBeUndefined()
    expect(fromConditions({ all: [{ any: [comparison] }] })).toBeUndefined()
    expect(fromConditions(comparison)?.rules).toHaveLength(1)
  })

  it('explains incomplete rules', () => {
    const rule = { attribute: 'environment.time', operator: 'TIME_BETWEEN', value: '9 to 5' }
    expect(ruleProblem(rule)).toMatch(/start and an end/)
    expect(ruleProblem({ ...rule, value: '09:00, 17:00' })).toBeUndefined()
    expect(ruleProblem({ ...rule, operator: 'AT_LEAST', value: 'two' })).toBe('Enter a number')
    expect(ruleProblem({ ...rule, value: ' ' })).toBe('Enter a value')
  })

  it('reads as a sentence', () => {
    expect(
      describe({
        all: [
          { attribute: 'user.department', operator: 'EQUALS', value: 'Finance' },
          { not: { attribute: 'environment.ip', operator: 'IP_IN_RANGE', value: ['10.0.0.0/8'] } },
        ],
      }),
    ).toBe('Department is Finance and not (IP address is in network 10.0.0.0/8)')
  })
})
