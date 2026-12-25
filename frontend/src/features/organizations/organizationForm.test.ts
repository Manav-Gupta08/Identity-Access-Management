import { describe, expect, it } from 'vitest'
import { keyFrom } from '@/features/roles/RoleDialog'
import { organizationSchema, slugify } from './organizationForm'

describe('suggested identifiers', () => {
  it('derives an organization identifier from its name', () => {
    expect(slugify('Acme & Söhne GmbH')).toBe('acme-sohne-gmbh')
    expect(slugify('  --Northwind--  ')).toBe('northwind')
  })

  it('derives a role key from its name', () => {
    expect(keyFrom('Billing admin (EU)')).toBe('BILLING_ADMIN_EU')
    expect(keyFrom('2nd line')).toBe('ND_LINE')
  })

  it.each(['ab', 'Acme', '-acme', 'acme-', 'acme corp', 'a'.repeat(64)])('refuses %s', (slug) => {
    expect(organizationSchema.safeParse({ name: 'Acme', slug }).success).toBe(false)
  })
})
