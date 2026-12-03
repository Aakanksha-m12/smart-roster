import { Component } from 'react'
import type { ErrorInfo, ReactNode } from 'react'

interface Props {
  children: ReactNode
}

interface State {
  error: Error | null
}

/**
 * Last line of defence for an unexpected render error. Without it React unmounts
 * the whole tree and the reviewer sees a blank page. The fallback offers a reload
 * and a way back to the sign-in screen; the technical message is development only.
 */
export class ErrorBoundary extends Component<Props, State> {
  state: State = { error: null }

  static getDerivedStateFromError(error: Error): State {
    return { error }
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error('Unhandled UI error', error, info.componentStack)
  }

  render() {
    const { error } = this.state
    if (!error) {
      return this.props.children
    }

    return (
      <div className="login-screen">
        <div className="crash-card">
          <div className="brand large">
            <span className="brand-mark" aria-hidden="true">
              SR
            </span>
            <div>
              <strong>Smart Roster</strong>
              <span>Datastraw</span>
            </div>
          </div>
          <h1>Something went wrong</h1>
          <p>The page hit an unexpected error. Your roster data is safe.</p>
          {import.meta.env.DEV && <pre>{error.message}</pre>}
          <div className="crash-actions">
            <button
              type="button"
              className="btn primary"
              onClick={() => window.location.reload()}
            >
              Reload page
            </button>
            <a className="btn ghost" href="/">
              Back to sign in
            </a>
          </div>
        </div>
      </div>
    )
  }
}
