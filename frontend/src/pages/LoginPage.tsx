import { useState } from 'react'
import type { FormEvent } from 'react'
import { errorMessage } from '../api/client'
import { useAuth } from '../auth/AuthContext'

/**
 * Demo credentials are opt-in. Only a build that explicitly sets
 * VITE_DEMO_ACCOUNTS=true advertises the seeded logins, so a default build never
 * publishes accounts that do not exist on the server.
 */
const DEMO_ACCOUNTS_ENABLED =
  (import.meta.env as Record<string, string | undefined>).VITE_DEMO_ACCOUNTS === 'true'

const DEMO_ACCOUNTS = [
  {
    label: 'Administrator',
    email: 'admin@datastraw.in',
    password: 'Admin@12345',
    detail: 'Generate, edit and publish any roster',
  },
  {
    label: 'Pod lead',
    email: 'alpha.lead@datastraw.in',
    password: 'PodLead@12345',
    detail: 'Edit and approve inside one pod',
  },
  {
    label: 'Employee',
    email: 'employee@datastraw.in',
    password: 'Employee@12345',
    detail: 'Read only, own row',
  },
]

export function LoginPage() {
  const { login } = useAuth()
  const [email, setEmail] = useState(DEMO_ACCOUNTS_ENABLED ? 'admin@datastraw.in' : '')
  const [password, setPassword] = useState(DEMO_ACCOUNTS_ENABLED ? 'Admin@12345' : '')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await login(email.trim(), password)
    } catch (cause) {
      setError(errorMessage(cause))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="login-screen">
      <div className="login-panel">
        <div className="login-intro">
          <div className="brand large">
            <span className="brand-mark" aria-hidden="true">
              SR
            </span>
            <div>
              <strong>Smart Roster</strong>
              <span>Datastraw</span>
            </div>
          </div>
          <h1>Plan the month, then defend it.</h1>
          <p>
            One grid for the company, pods, brands, processes and the individual. Coverage,
            conflicts and leave impact are recomputed from the data you are allowed to see.
          </p>
          <ul className="login-points">
            <li>Constraint-aware generation with a fixed seed</li>
            <li>Conflicts re-checked against current master data</li>
            <li>Scoped sessions, CSRF and an audit trail</li>
          </ul>
        </div>

        <form className="login-card" onSubmit={submit}>
          <h2>Sign in</h2>
          {error && <div className="form-error">{error}</div>}
          <label className="field">
            <span>Work email</span>
            <input
              type="email"
              autoComplete="username"
              value={email}
              onChange={(event) => setEmail(event.target.value)}
              required
            />
          </label>
          <label className="field">
            <span>Password</span>
            <input
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              required
            />
          </label>
          <button type="submit" className="btn primary block" disabled={busy}>
            {busy ? 'Signing in…' : 'Sign in'}
          </button>

          <p className="login-note">
            Accounts are created by an administrator — there is no public sign-up. Ask your
            roster admin for access.
          </p>

          {DEMO_ACCOUNTS_ENABLED && (
            <div className="demo-accounts">
              <p>Assessment demo accounts</p>
              <div className="demo-hint">
                Click one to fill the form. Any account an administrator creates signs in
                through the same form.
              </div>
              {DEMO_ACCOUNTS.map((account) => (
                <button
                  key={account.email}
                  type="button"
                  className="demo-account"
                  onClick={() => {
                    setEmail(account.email)
                    setPassword(account.password)
                    setError(null)
                  }}
                >
                  <span className="demo-role">{account.label}</span>
                  <span className="demo-email">{account.email}</span>
                  <span className="demo-detail">{account.detail}</span>
                </button>
              ))}
            </div>
          )}
        </form>
      </div>
    </div>
  )
}
