import { z } from 'zod'

export const organizationSchema = z.object({
  name: z.string().trim().min(1, 'Enter a name').max(120, 'Use at most 120 characters'),
  slug: z
    .string()
    .trim()
    .min(3, 'Use at least 3 characters')
    .max(63, 'Use at most 63 characters')
    .regex(
      /^[a-z0-9]+(-[a-z0-9]+)*$/,
      'Use lowercase letters and digits, separated by single hyphens',
    ),
})

export type OrganizationInput = z.infer<typeof organizationSchema>

/** Suggests an identifier from a name: "Acme & Söhne" becomes "acme-sohne". */
export const slugify = (name: string) =>
  name
    .normalize('NFKD')
    .replaceAll(/\p{Mark}/gu, '')
    .toLowerCase()
    .replaceAll(/[^a-z0-9]+/g, '-')
    .slice(0, 63)
    .replaceAll(/^-|-$/g, '')
