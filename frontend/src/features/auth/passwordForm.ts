import { z } from 'zod'

/** The shortest password any organization accepts. Stricter rules are explained by the server. */
export const newPassword = z
  .string()
  .min(8, 'Use at least 8 characters')
  .max(128, 'Use at most 128 characters')

export const displayName = z
  .string()
  .trim()
  .min(1, 'Enter your name')
  .max(120, 'Use at most 120 characters')

export const PASSWORD_HINT =
  'A few unrelated words work well. Common and previously leaked passwords are refused.'
