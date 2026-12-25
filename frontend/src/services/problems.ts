import type { FieldValues, Path, UseFormReturn } from 'react-hook-form'
import { ApiError, NetworkError } from './http'

/** What to tell the person about a failed request. */
export function messageOf(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.problems.length > 0) return error.problems.join('. ')
    if (error.code === 'internal_error' && error.correlationId) {
      return `${error.message} Reference: ${error.correlationId}`
    }
    if (error.fields.length > 0) {
      return error.fields.map(({ field, message }) => `${field} ${message}`).join('. ')
    }
    return error.message
  }
  if (error instanceof NetworkError) return error.message
  return 'Something went wrong. Please try again.'
}

export const hasCode = (error: unknown, code: string) =>
  error instanceof ApiError && error.code === code

/** Puts the server's complaints next to the fields they concern, and the rest above the form. */
export function showProblem<T extends FieldValues>(error: unknown, form: UseFormReturn<T>): void {
  const values = form.getValues()
  if (hasCode(error, 'password_rejected')) {
    const field = ['newPassword', 'password'].find((name) => name in values)
    if (field) return form.setError(field as Path<T>, { message: messageOf(error) })
  }
  const fields = error instanceof ApiError ? error.fields : []
  const known = fields.filter(({ field }) => field in values)
  for (const { field, message } of known) {
    form.setError(field as Path<T>, { message: message.charAt(0).toUpperCase() + message.slice(1) })
  }
  if (known.length === 0 || known.length < fields.length) {
    form.setError('root', { message: messageOf(error) })
  }
}
