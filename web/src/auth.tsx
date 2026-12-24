import { createContext, ReactNode, useCallback, useContext, useEffect, useState } from 'react'
import { api, refresh, setToken, signedOutListeners } from './api'

export interface Me {
  id: string; displayName: string; email?: string; phone?: string; preferredLanguage: string
  largeText: boolean; highContrast: boolean; elderlyMode: boolean; mfaEnabled: boolean; mfaSession: boolean; platformAdmin: boolean
}

const Ctx = createContext<{ me: Me | null; ready: boolean; signIn: (t: string) => Promise<void>; signOut: () => Promise<void>; reload: () => Promise<void> }>(null!)
export const useAuth = () => useContext(Ctx)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [me, setMe] = useState<Me | null>(null)
  const [ready, setReady] = useState(false)
  const reload = useCallback(async () => setMe(await api<Me>('GET', '/me')), [])

  useEffect(() => {
    const out = () => { setToken(null); setMe(null) }
    signedOutListeners.add(out)
    refresh().then(ok => (ok ? reload() : undefined)).catch(() => {}).finally(() => setReady(true))
    return () => { signedOutListeners.delete(out) }
  }, [reload])

  useEffect(() => {
    const c = document.documentElement.classList
    c.toggle('large-text', !!me?.largeText)
    c.toggle('high-contrast', !!me?.highContrast)
    c.toggle('elderly', !!me?.elderlyMode)
  }, [me])

  const signIn = async (token: string) => { setToken(token); await reload() }
  const signOut = async () => {
    await api('POST', '/auth/logout').catch(() => {})
    setToken(null); setMe(null)
  }
  return <Ctx.Provider value={{ me, ready, signIn, signOut, reload }}>{children}</Ctx.Provider>
}
