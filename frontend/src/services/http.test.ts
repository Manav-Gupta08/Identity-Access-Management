import { HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { useStepUp } from '@/stores/stepUp'
import { anonymous, answer, problem, serveSession } from '@/test/server'
import { ApiError, http, withQuery } from './http'

describe('http client', () => {
  it('fetches a CSRF token first and echoes it on writes', async () => {
    document.cookie = 'XSRF-TOKEN=; path=/; max-age=0'
    serveSession(anonymous)
    let header: string | null = null
    answer('post', '/things', (request) => {
      header = request.headers.get('X-XSRF-TOKEN')
      return new HttpResponse(null, { status: 204 })
    })
    await http.post('/api/v1/things', {})
    expect(header).toBe('csrf-1')
  })

  it('repeats a request once the person confirmed their identity', async () => {
    serveSession(anonymous)
    let calls = 0
    answer('delete', '/things/1', () => {
      calls += 1
      return calls === 1
        ? problem(403, 'step_up_required', 'Confirm your identity to continue')
        : HttpResponse.json({ removed: true })
    })
    const result = http.delete<{ removed: boolean }>('/api/v1/things/1')
    await expect.poll(() => useStepUp.getState().open).toBe(true)
    useStepUp.getState().settle(true)
    await expect(result).resolves.toEqual({ removed: true })
    expect(calls).toBe(2)
  })

  it('gives up when the confirmation is cancelled', async () => {
    serveSession(anonymous)
    let calls = 0
    answer('delete', '/things/1', () => {
      calls += 1
      return problem(403, 'step_up_required', 'Confirm your identity to continue')
    })
    const result = http.delete('/api/v1/things/1').catch((error: unknown) => error)
    await expect.poll(() => useStepUp.getState().open).toBe(true)
    useStepUp.getState().settle(false)
    expect(await result).toMatchObject({ code: 'step_up_required' })
    expect(calls).toBe(1)
  })

  it('exposes what the problem document says', async () => {
    answer('get', '/things', () =>
      problem(400, 'validation_failed', 'The request is not valid', {
        errors: [{ field: 'name', message: 'must not be blank' }],
        correlationId: 'abc',
      }),
    )
    const error = await http.get('/api/v1/things').catch((caught: unknown) => caught)
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({
      status: 400,
      code: 'validation_failed',
      correlationId: 'abc',
      fields: [{ field: 'name', message: 'must not be blank' }],
    })
  })

  it('leaves empty filters out of the address', () => {
    expect(withQuery('/users', { search: '', page: 0, mfa: undefined, status: 'ACTIVE' })).toBe(
      '/users?page=0&status=ACTIVE',
    )
  })
})
