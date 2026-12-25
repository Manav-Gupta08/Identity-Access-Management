import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterAll, afterEach, beforeAll, vi } from 'vitest'
import { useStepUp } from '@/stores/stepUp'
import { useToasts } from '@/stores/toasts'
import { server } from './server'

// Browsers resolve relative addresses against the page; Node's fetch does not know one.
const nodeFetch = globalThis.fetch
const browserFetch: typeof fetch = (input, init) =>
  nodeFetch(typeof input === 'string' ? new URL(input, window.location.origin) : input, init)

class ResizeObserverStub implements ResizeObserver {
  private readonly report: ResizeObserverCallback
  constructor(report: ResizeObserverCallback) {
    this.report = report
  }
  observe() {
    this.report([{ contentRect: { width: 640 } } as ResizeObserverEntry], this)
  }
  unobserve() {}
  disconnect() {}
}

beforeAll(() => {
  server.listen({ onUnhandledFrame: 'error' })
  const intercepted = globalThis.fetch
  globalThis.fetch = (input, init) =>
    intercepted === nodeFetch
      ? browserFetch(input, init)
      : intercepted(
          typeof input === 'string' ? new URL(input, window.location.origin) : input,
          init,
        )
  vi.stubGlobal('ResizeObserver', ResizeObserverStub)
  window.scrollTo = () => {}
  // Only the parts of modal dialogs that matter to these tests, where the environment lacks them.
  HTMLDialogElement.prototype.showModal ??= function showModal(this: HTMLDialogElement) {
    this.open = true
  }
  HTMLDialogElement.prototype.close ??= function close(this: HTMLDialogElement) {
    this.open = false
  }
})

afterEach(() => {
  cleanup()
  server.resetHandlers()
  useToasts.setState({ toasts: [] })
  useStepUp.getState().settle(false)
})

afterAll(() => server.close())
