export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string, public nextAction?: string) { super(message) }
}

let accessToken: string | null = null
let refreshing: Promise<boolean> | null = null
export const signedOutListeners = new Set<() => void>()

/** One refresh at a time, across tabs too: reusing a rotated refresh token ends the session. */
export function refresh(): Promise<boolean> {
  const run = async () => {
    try {
      const res = await fetch('/api/v1/auth/refresh', { method: 'POST', headers: { 'X-Requested-With': 'web' } })
      accessToken = res.ok ? (await res.json()).accessToken : null
    } catch { return false }
    return accessToken !== null
  }
  refreshing ??= (navigator.locks ? navigator.locks.request('oryavena-refresh', run) : run())
    .finally(() => { refreshing = null }) as Promise<boolean>
  return refreshing
}

export function setToken(token: string | null) { accessToken = token }

async function send(method: string, path: string, body?: unknown): Promise<Response> {
  const headers: Record<string, string> = { 'X-Requested-With': 'web' }
  // Public and cookie-based endpoints get no bearer token: an expired one would make them fail (sign-out included).
  if (accessToken && !path.startsWith('/public/') && !path.startsWith('/auth/')) headers.Authorization = `Bearer ${accessToken}`
  const form = body instanceof FormData
  if (body !== undefined && !form) headers['Content-Type'] = 'application/json'
  try {
    return await fetch(`/api/v1${path}`, { method, headers, body: form ? body : body === undefined ? undefined : JSON.stringify(body) })
  } catch {
    throw new ApiError(0, 'OFFLINE', 'You appear to be offline.', 'Check your connection and try again. In an emergency call 112.')
  }
}

async function checked(method: string, path: string, body?: unknown): Promise<Response> {
  let res = await send(method, path, body)
  if (res.status === 401 && !path.startsWith('/auth/') && !path.startsWith('/public/')) {
    if (await refresh()) res = await send(method, path, body)
    else signedOutListeners.forEach(f => f())
  }
  if (!res.ok) {
    const p = await res.json().catch(() => ({}))
    throw new ApiError(res.status, p.code ?? 'ERROR', p.detail ?? 'The request failed.', p.nextAction)
  }
  return res
}

export async function api<T = void>(method: string, path: string, body?: unknown): Promise<T> {
  const text = await (await checked(method, path, body)).text()
  return (text ? JSON.parse(text) : undefined) as T
}

export async function download(path: string, filename: string) {
  const url = URL.createObjectURL(await (await checked('GET', path)).blob())
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  a.click()
  URL.revokeObjectURL(url)
}
