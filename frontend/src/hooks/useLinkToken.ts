import { useEffect, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

/**
 * Reads a one-time token from the address fragment, which browsers never send to a server, and
 * then removes it so it does not stay in the history.
 */
export function useLinkToken(): { token: string | null; params: URLSearchParams } {
  const { hash, pathname } = useLocation()
  const navigate = useNavigate()
  const [params] = useState(() => new URLSearchParams(hash.slice(1)))
  useEffect(() => {
    if (hash) void navigate(pathname, { replace: true })
  }, [hash, pathname, navigate])
  return { token: params.get('token'), params }
}
