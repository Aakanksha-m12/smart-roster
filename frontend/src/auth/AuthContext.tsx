import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { api } from '../api/client'
import type { Me } from '../api/types'

interface AuthContextValue {
  me: Me | null
  loading: boolean
  login: (email: string, password: string) => Promise<void>
  logout: () => Promise<void>
  refresh: () => Promise<void>
}

const AuthContext = createContext<AuthContextValue | null>(null)

const ANONYMOUS: Me = { authenticated: false, mustChangePassword: false }

export function AuthProvider({ children }: { children: ReactNode }) {
  const [me, setMe] = useState<Me | null>(null)
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    let cancelled = false
    api
      .me()
      .then((next) => {
        if (!cancelled) {
          setMe(next)
        }
      })
      .catch(() => {
        if (!cancelled) {
          setMe(ANONYMOUS)
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false)
        }
      })
    return () => {
      cancelled = true
    }
  }, [])

  const login = useCallback(async (email: string, password: string) => {
    const next = await api.login(email, password)
    setMe(next)
  }, [])

  const logout = useCallback(async () => {
    await api.logout()
    setMe(await api.me())
  }, [])

  const refresh = useCallback(async () => {
    setMe(await api.me())
  }, [])

  const value = useMemo(
    () => ({ me, loading, login, logout, refresh }),
    [me, loading, login, logout, refresh],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext)
  if (!context) {
    throw new Error('useAuth must be used inside AuthProvider')
  }
  return context
}

export function roleLabel(role: string | undefined): string {
  switch (role) {
    case 'ADMIN':
      return 'Administrator'
    case 'POD_LEAD':
      return 'Pod lead'
    case 'EMPLOYEE':
      return 'Employee'
    default:
      return 'Signed in'
  }
}
