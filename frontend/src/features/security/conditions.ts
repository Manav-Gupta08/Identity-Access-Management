import type { Condition } from '@/services/types'

/** One comparison as edited in the form. Lists and ranges are typed as text. */
export interface Rule {
  attribute: string
  operator: string
  value: string
}

export interface RuleSet {
  match: 'all' | 'any'
  rules: Rule[]
}

export const operatorNames: Record<string, string> = {
  EQUALS: 'is',
  NOT_EQUALS: 'is not',
  IN: 'is one of',
  NOT_IN: 'is none of',
  CONTAINS: 'contains',
  STARTS_WITH: 'starts with',
  AT_LEAST: 'is at least',
  AT_MOST: 'is at most',
  IP_IN_RANGE: 'is in network',
  TIME_BETWEEN: 'is between',
}

const attributeNames: Record<string, string> = {
  'user.id': 'Member ID',
  'user.email': 'Email',
  'user.email_domain': 'Email domain',
  'user.job_title': 'Job title',
  'user.department': 'Department',
  'user.roles': 'Organization roles',
  'resource.type': 'Resource type',
  'resource.id': 'Resource ID',
  'resource.name': 'Resource name',
  'resource.application_type': 'Application type',
  'resource.application_roles': 'Roles in the application',
  action: 'Action',
  'organization.id': 'Organization ID',
  'organization.slug': 'Organization identifier',
  'environment.ip': 'IP address',
  'environment.time': 'Time of day (UTC)',
  'environment.day_of_week': 'Day of the week (UTC)',
  'environment.assurance_level': 'Sign-in strength (1 or 2)',
  'environment.auth_methods': 'Sign-in methods',
}

export const attributeName = (attribute: string) =>
  attributeNames[attribute] ?? attribute.replace('user.attributes.', 'Attribute ')

const LISTS = new Set(['IN', 'NOT_IN', 'IP_IN_RANGE', 'TIME_BETWEEN'])
const NUMBERS = new Set(['AT_LEAST', 'AT_MOST'])

/** Operators that make sense for an attribute, most common first. */
export function operatorsFor(attribute: string): string[] {
  switch (attribute) {
    case 'environment.ip':
      return ['IP_IN_RANGE', 'EQUALS', 'NOT_EQUALS']
    case 'environment.time':
      return ['TIME_BETWEEN']
    case 'environment.assurance_level':
      return ['AT_LEAST', 'AT_MOST', 'EQUALS']
    case 'user.roles':
    case 'resource.application_roles':
    case 'environment.auth_methods':
      return ['CONTAINS']
    default:
      return attribute.startsWith('user.attributes.')
        ? ['EQUALS', 'NOT_EQUALS', 'IN', 'NOT_IN', 'CONTAINS', 'STARTS_WITH', 'AT_LEAST', 'AT_MOST']
        : ['EQUALS', 'NOT_EQUALS', 'IN', 'NOT_IN', 'CONTAINS', 'STARTS_WITH']
  }
}

export function valueHint(operator: string): string {
  if (operator === 'TIME_BETWEEN') return '09:00, 17:00'
  if (operator === 'IP_IN_RANGE') return '10.0.0.0/8, 192.168.1.0/24'
  if (LISTS.has(operator)) return 'Separate values with commas'
  return 'Value'
}

export function toConditions({ match, rules }: RuleSet): Condition {
  const comparisons = rules.map(({ attribute, operator, value }) => {
    const items = value
      .split(',')
      .map((item) => item.trim())
      .filter(Boolean)
    return {
      attribute,
      operator,
      value: LISTS.has(operator) ? items : NUMBERS.has(operator) ? Number(value) : value.trim(),
    }
  })
  return { [match]: comparisons }
}

/** Reads stored conditions into the form, or returns nothing when they are nested too deeply for it. */
export function fromConditions(conditions: Condition): RuleSet | undefined {
  if (conditions.attribute) return fromConditions({ all: [conditions] })
  const match = conditions.all ? 'all' : conditions.any ? 'any' : undefined
  const children = match && conditions[match]
  if (!match || !children?.every((child) => child.attribute && child.operator)) return undefined
  return {
    match,
    rules: children.map((child) => ({
      attribute: child.attribute!,
      operator: child.operator!.toUpperCase(),
      value: Array.isArray(child.value) ? child.value.join(', ') : String(child.value),
    })),
  }
}

/** Explains why a rule is incomplete, before the server has to. */
export function ruleProblem({ operator, value }: Rule): string | undefined {
  if (value.trim() === '') return 'Enter a value'
  if (NUMBERS.has(operator) && Number.isNaN(Number(value))) return 'Enter a number'
  if (operator === 'TIME_BETWEEN' && !/^\s*\d{2}:\d{2}\s*,\s*\d{2}:\d{2}\s*$/.test(value)) {
    return 'Enter a start and an end such as 09:00, 17:00'
  }
  return undefined
}

/** Conditions as a sentence, for lists. */
export function describe(conditions: Condition): string {
  if (conditions.not) return `not (${describe(conditions.not)})`
  const group = conditions.all ?? conditions.any
  if (group) {
    const word = conditions.all ? ' and ' : ' or '
    return group
      .map((child) => (child.all || child.any ? `(${describe(child)})` : describe(child)))
      .join(word)
  }
  const value = Array.isArray(conditions.value)
    ? conditions.value.join(conditions.operator === 'TIME_BETWEEN' ? ' and ' : ', ')
    : String(conditions.value)
  const operator = conditions.operator ?? ''
  return `${attributeName(conditions.attribute ?? '')} ${operatorNames[operator] ?? operator} ${value}`
}
