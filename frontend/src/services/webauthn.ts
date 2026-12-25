/** Converts between the JSON form of WebAuthn messages and the binary form browsers use. */

type Json = Record<string, unknown>

export const passkeysSupported = () =>
  typeof window.PublicKeyCredential === 'function' && 'credentials' in navigator

function decode(value: string): ArrayBuffer {
  const text = atob(value.replaceAll('-', '+').replaceAll('_', '/'))
  return Uint8Array.from(text, (character) => character.charCodeAt(0)).buffer
}

function encode(buffer: ArrayBuffer | null): string | undefined {
  if (!buffer) return undefined
  const text = Array.from(new Uint8Array(buffer), (byte) => String.fromCharCode(byte)).join('')
  return btoa(text).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '')
}

function descriptors(value: unknown): PublicKeyCredentialDescriptor[] {
  return ((value as Json[] | undefined) ?? []).map((item) => ({
    type: 'public-key',
    id: decode(item.id as string),
    ...(Array.isArray(item.transports) &&
      item.transports.length > 0 && { transports: item.transports as AuthenticatorTransport[] }),
  }))
}

function envelope(credential: PublicKeyCredential, response: Json): Json {
  return {
    id: credential.id,
    rawId: encode(credential.rawId),
    type: credential.type,
    authenticatorAttachment: credential.authenticatorAttachment ?? undefined,
    clientExtensionResults: credential.getClientExtensionResults(),
    response,
  }
}

export async function createPasskey(options: Json): Promise<Json> {
  const user = options.user as Json
  const publicKey = {
    ...options,
    challenge: decode(options.challenge as string),
    user: { ...user, id: decode(user.id as string) },
    excludeCredentials: descriptors(options.excludeCredentials),
  } as unknown as PublicKeyCredentialCreationOptions
  const credential = (await navigator.credentials.create({ publicKey })) as PublicKeyCredential
  const response = credential.response as AuthenticatorAttestationResponse
  return envelope(credential, {
    attestationObject: encode(response.attestationObject),
    clientDataJSON: encode(response.clientDataJSON),
    transports: response.getTransports(),
  })
}

export async function getPasskey(options: Json): Promise<Json> {
  const publicKey = {
    ...options,
    challenge: decode(options.challenge as string),
    allowCredentials: descriptors(options.allowCredentials),
  } as unknown as PublicKeyCredentialRequestOptions
  const credential = (await navigator.credentials.get({ publicKey })) as PublicKeyCredential
  const response = credential.response as AuthenticatorAssertionResponse
  return envelope(credential, {
    authenticatorData: encode(response.authenticatorData),
    clientDataJSON: encode(response.clientDataJSON),
    signature: encode(response.signature),
    userHandle: encode(response.userHandle),
  })
}

/** Turns the browser's terse errors into something a person can act on. */
export function passkeyProblem(error: unknown): string | undefined {
  if (!(error instanceof DOMException)) return undefined
  if (error.name === 'NotAllowedError') return 'The passkey request was cancelled or timed out.'
  if (error.name === 'InvalidStateError')
    return 'This device already has a passkey for your account.'
  return 'This device could not complete the passkey request.'
}
