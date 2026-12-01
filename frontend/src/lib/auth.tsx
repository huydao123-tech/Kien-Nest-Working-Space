import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { api, setUnauthorizedHandler, tokenStore } from './api'
import type { AuthResponse, Profile } from './types'

interface AuthState {
  user: Profile | null
  loading: boolean
  signIn: (response: AuthResponse) => void
  signOut: () => void
  reload: () => Promise<void>
}

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<Profile | null>(null)
  const [loading, setLoading] = useState(Boolean(tokenStore.get()))

  const signOut = useCallback(() => {
    tokenStore.clear()
    setUser(null)
  }, [])

  const reload = useCallback(async () => {
    if (!tokenStore.get()) return
    try {
      setUser(await api.get<Profile>('/api/auth/me'))
    } catch {
      signOut()
    } finally {
      setLoading(false)
    }
  }, [signOut])

  useEffect(() => {
    setUnauthorizedHandler(signOut)
    void reload()
  }, [reload, signOut])

  const signIn = useCallback((response: AuthResponse) => {
    tokenStore.set(response.accessToken)
    setUser(response.user)
    void reload()
  }, [reload])

  const value = useMemo(() => ({ user, loading, signIn, signOut, reload }), [user, loading, signIn, signOut, reload])
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const value = useContext(AuthContext)
  if (!value) throw new Error('useAuth phải nằm trong AuthProvider')
  return value
}

// Token khách vãng lai theo từng đơn (POST /api/auth/guest), chỉ giữ trong phiên trình duyệt.
const guestKey = (bookingId: number) => `cowork.guest.${bookingId}`
export const guestStore = {
  get: (bookingId: number) => sessionStorage.getItem(guestKey(bookingId)),
  set: (bookingId: number, token: string) => sessionStorage.setItem(guestKey(bookingId), token),
}

/** Token dùng để thao tác một đơn: token khách vãng lai của đơn đó nếu có, không thì token đang đăng nhập. */
export function bookingAuth(bookingId: number) {
  return { token: guestStore.get(bookingId) ?? tokenStore.get() }
}
