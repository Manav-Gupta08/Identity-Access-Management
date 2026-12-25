import type { ApplicationType, AuthMethod } from '@/services/types'

export const typeNames: Record<ApplicationType, { name: string; text: string }> = {
  WEB: {
    name: 'Web application',
    text: 'Runs on a server that can keep a secret. Signs people in and can stay connected.',
  },
  SPA: {
    name: 'Single-page application',
    text: 'Runs entirely in the browser, so it gets no secret and no refresh token.',
  },
  NATIVE: {
    name: 'Mobile or desktop application',
    text: 'Installed on a device, so it gets no secret and no refresh token.',
  },
  MACHINE: {
    name: 'Service',
    text: 'Calls APIs on its own behalf, without a person signing in.',
  },
}

export const methodNames: Record<AuthMethod, string> = {
  PASSWORD: 'Password',
  TOTP: 'Authenticator app',
  RECOVERY_CODE: 'Recovery code',
  PASSKEY: 'Passkey',
}
