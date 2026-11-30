import { useAuth } from './auth/AuthContext'
import { Shell } from './components/Shell'
import { LoginPage } from './pages/LoginPage'

export default function App() {
  const { me, loading } = useAuth()

  if (loading) {
    return (
      <div className="boot">
        <span className="spinner" aria-hidden="true" />
        <span>Loading workspace…</span>
      </div>
    )
  }

  if (!me?.authenticated) {
    return <LoginPage />
  }

  return <Shell />
}
