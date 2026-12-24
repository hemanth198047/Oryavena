import * as SecureStore from 'expo-secure-store'

const BASE = process.env.EXPO_PUBLIC_API_URL ?? 'http://10.0.2.2:8080'
const KEY = 'oryavena_refresh'

export class ApiError extends Error {
  constructor(public status: number, message: string) { super(message) }
}

let access: string | null = null
let refreshing: Promise<boolean> | null = null
export const signedOut = { handler: () => {} }

async function send(method: string, path: string, body?: unknown): Promise<Response> {
  // Health data never travels unencrypted outside local development.
  if (!__DEV__ && !BASE.startsWith('https://')) throw new ApiError(0, 'This build has no secure server address.')
  const headers: Record<string, string> = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (access && !path.startsWith('/public/') && !path.startsWith('/auth/')) headers.Authorization = `Bearer ${access}`
  try {
    return await fetch(`${BASE}/api/v1${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
  } catch {
    throw new ApiError(0, 'You appear to be offline. In an emergency call 112.')
  }
}

async function parse(res: Response) {
  const text = await res.text()
  let data: any
  try { data = text ? JSON.parse(text) : undefined } catch { data = undefined }
  if (!res.ok) throw new ApiError(res.status, [data?.detail ?? 'The request failed.', data?.nextAction].filter(Boolean).join(' '))
  return data
}

async function keep(tokens: { accessToken: string; refreshToken: string }) {
  access = tokens.accessToken
  await SecureStore.setItemAsync(KEY, tokens.refreshToken)
}

/** One at a time: reusing a rotated refresh token ends the session. */
export function refresh(): Promise<boolean> {
  refreshing ??= (async () => {
    const token = await SecureStore.getItemAsync(KEY)
    if (!token) return false
    const res = await send('POST', '/auth/mobile/refresh', { refreshToken: token })
    if (res.status === 401) await SecureStore.deleteItemAsync(KEY)
    if (!res.ok) return false
    await keep(await parse(res))
    return true
  })().finally(() => { refreshing = null })
  return refreshing
}

export async function login(contact: string, password: string, code?: string) {
  await keep(await parse(await send('POST', '/auth/mobile/login', { contact, password, totp: code || null })))
}

export async function logout() {
  const token = await SecureStore.getItemAsync(KEY)
  access = null
  await SecureStore.deleteItemAsync(KEY)
  if (token) await send('POST', '/auth/mobile/logout', { refreshToken: token }).catch(() => {})
}

export async function api<T = any>(method: string, path: string, body?: unknown): Promise<T> {
  let res = await send(method, path, body)
  if (res.status === 401 && !path.startsWith('/public/')) {
    if (await refresh()) res = await send(method, path, body)
    else signedOut.handler()
  }
  return parse(res)
}
