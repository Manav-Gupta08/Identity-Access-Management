import { useStepUp } from '@/stores/stepUp'

export interface FieldProblem {
  field: string
  message: string
}

/** A refused request, carrying what the API's problem document said. */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly fields: FieldProblem[]
  readonly problems: string[]
  readonly retryAfterSeconds?: number
  readonly correlationId?: string

  constructor(status: number, body: Record<string, unknown> = {}) {
    super(typeof body.detail === 'string' ? body.detail : 'Something went wrong. Please try again.')
    this.name = 'ApiError'
    this.status = status
    this.code = typeof body.code === 'string' ? body.code : 'internal_error'
    this.fields = Array.isArray(body.errors) ? (body.errors as FieldProblem[]) : []
    this.problems = Array.isArray(body.problems) ? (body.problems as string[]) : []
    if (typeof body.retryAfterSeconds === 'number') this.retryAfterSeconds = body.retryAfterSeconds
    if (typeof body.correlationId === 'string') this.correlationId = body.correlationId
  }
}

/** The request never got an answer: offline, or the server is unreachable. */
export class NetworkError extends Error {
  constructor() {
    super('The service cannot be reached. Check your connection and try again.')
    this.name = 'NetworkError'
  }
}

export type Query = Record<string, string | number | boolean | undefined | null>

export function withQuery(path: string, query: Query = {}): string {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value))
  }
  const text = params.toString()
  return text ? `${path}?${text}` : path
}

function csrfToken(): string | undefined {
  const entry = document.cookie.split('; ').find((cookie) => cookie.startsWith('XSRF-TOKEN='))
  return entry && decodeURIComponent(entry.slice('XSRF-TOKEN='.length))
}

type SessionLossListener = (code: 'unauthenticated' | 'action_required') => void
let onSessionLoss: SessionLossListener = () => {}

/** Registers what happens when the server says the session no longer allows anything. */
export function listenForSessionLoss(listener: SessionLossListener): void {
  onSessionLoss = listener
}

async function send(method: string, path: string, body?: unknown, signal?: AbortSignal) {
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json' }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (method !== 'GET') {
    // Any read hands out the token cookie; this covers a write as the very first request.
    if (!csrfToken()) await fetch('/api/v1/auth/session', { credentials: 'same-origin' })
    headers['X-XSRF-TOKEN'] = csrfToken() ?? ''
  }
  const init: RequestInit = { method, headers, credentials: 'same-origin' }
  if (body !== undefined) init.body = JSON.stringify(body)
  if (signal) init.signal = signal
  try {
    return await fetch(path, init)
  } catch (error) {
    if (signal?.aborted) throw error
    throw new NetworkError()
  }
}

async function failure(response: Response): Promise<ApiError> {
  const body = await response.json().catch(() => ({}))
  return new ApiError(response.status, body as Record<string, unknown>)
}

/**
 * Sends a request. When the server wants a fresh proof of identity first, asks for it and then
 * repeats the request once, so callers never deal with step-up themselves.
 */
async function request(method: string, path: string, body?: unknown, signal?: AbortSignal) {
  let response = await send(method, path, body, signal)
  if (response.ok) return response

  let error = await failure(response)
  if (error.code === 'step_up_required' && (await useStepUp.getState().ask())) {
    response = await send(method, path, body, signal)
    if (response.ok) return response
    error = await failure(response)
  }
  if (error.code === 'unauthenticated' || error.code === 'action_required')
    onSessionLoss(error.code)
  throw error
}

async function json<T>(response: Response): Promise<T> {
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

export const http = {
  get: async <T>(path: string, query?: Query, signal?: AbortSignal) =>
    json<T>(await request('GET', withQuery(path, query), undefined, signal)),
  post: async <T = void>(path: string, body?: unknown) =>
    json<T>(await request('POST', path, body)),
  put: async <T = void>(path: string, body: unknown) => json<T>(await request('PUT', path, body)),
  patch: async <T = void>(path: string, body: unknown) =>
    json<T>(await request('PATCH', path, body)),
  delete: async <T = void>(path: string) => json<T>(await request('DELETE', path)),
  /** Fetches a file and hands it to the browser as a download. */
  download: async (path: string, query: Query, filename: string) => {
    const response = await request('GET', withQuery(path, query))
    const url = URL.createObjectURL(await response.blob())
    const link = document.createElement('a')
    link.href = url
    link.download = filename
    link.click()
    URL.revokeObjectURL(url)
  },
}
