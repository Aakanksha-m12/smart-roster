import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import type { RosterSummary } from '../api/types'
import { roleLabel, useAuth } from '../auth/AuthContext'
import { ChangePasswordDialog } from './ChangePasswordDialog'
import { Banner } from './Feedback'
import { ConflictsPage } from '../pages/ConflictsPage'
import { LeavePage } from '../pages/LeavePage'
import { MasterDataPage } from '../pages/MasterDataPage'
import { RosterPage } from '../pages/RosterPage'

type Tab = 'roster' | 'conflicts' | 'leave' | 'master'

const TABS: Array<{ id: Tab; label: string }> = [
  { id: 'roster', label: 'Roster' },
  { id: 'conflicts', label: 'Conflicts' },
  { id: 'leave', label: 'Leave' },
  { id: 'master', label: 'Master data' },
]

function currentMonth(): string {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
}

export function Shell() {
  const { me, logout } = useAuth()
  const canManage = me?.role === 'ADMIN' || me?.role === 'POD_LEAD'

  const [tab, setTab] = useState<Tab>('roster')
  const [month, setMonth] = useState(currentMonth)
  const [versions, setVersions] = useState<RosterSummary[]>([])
  const [version, setVersion] = useState<number | null>(null)
  const [reloadToken, setReloadToken] = useState(0)
  const [passwordOpen, setPasswordOpen] = useState(false)
  const [notice, setNotice] = useState<{ kind: 'ok' | 'error'; text: string } | null>(null)

  const refresh = useCallback(() => {
    setReloadToken((token) => token + 1)
  }, [])

  const selectVersion = useCallback((next: number) => {
    setVersion(next)
  }, [])

  useEffect(() => {
    let cancelled = false
    api
      .listRosters()
      .then((list) => {
        if (!cancelled && list.length > 0) {
          setMonth(list[0].month)
        }
      })
      .catch(() => undefined)
    return () => {
      cancelled = true
    }
  }, [])

  useEffect(() => {
    let cancelled = false
    api
      .versions(month)
      .then((list) => {
        if (cancelled) {
          return
        }
        setVersions(list)
        setVersion((previous) =>
          previous != null && list.some((entry) => entry.version === previous)
            ? previous
            : list[0]?.version ?? null,
        )
      })
      .catch(() => {
        if (!cancelled) {
          setVersions([])
          setVersion(null)
        }
      })
    return () => {
      cancelled = true
    }
  }, [month, reloadToken])

  async function signOut() {
    try {
      await logout()
    } catch {
      setNotice({ kind: 'error', text: 'Could not sign out cleanly. Reload the page.' })
    }
  }

  return (
    <div className="app-shell">
      <header className="app-header">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true">
            SR
          </span>
          <div>
            <strong>Smart Roster</strong>
            <span>Datastraw</span>
          </div>
        </div>

        <nav className="tabs" aria-label="Sections">
          {TABS.filter((entry) => entry.id !== 'conflicts' || canManage).map((entry) => (
            <button
              key={entry.id}
              type="button"
              className={`tab${tab === entry.id ? ' active' : ''}`}
              aria-current={tab === entry.id ? 'page' : undefined}
              onClick={() => setTab(entry.id)}
            >
              {entry.label}
            </button>
          ))}
        </nav>

        <div className="header-actions">
          <label className="month-field">
            <span>Month</span>
            <input
              type="month"
              value={month}
              onChange={(event) => {
                if (event.target.value) {
                  setMonth(event.target.value)
                }
              }}
            />
          </label>
          <div className="user-chip">
            <span>{me?.displayName ?? me?.email}</span>
            <small>{roleLabel(me?.role)}</small>
          </div>
          <button
            type="button"
            className="btn ghost small"
            onClick={() => setPasswordOpen(true)}
          >
            Password
          </button>
          <button type="button" className="btn ghost small" onClick={() => void signOut()}>
            Sign out
          </button>
        </div>
      </header>

      <main className="app-main">
        {notice && (
          <Banner kind={notice.kind} onDismiss={() => setNotice(null)}>
            {notice.text}
          </Banner>
        )}

        {tab === 'roster' && (
          <RosterPage
            month={month}
            version={version}
            versions={versions}
            onSelectVersion={selectVersion}
            onRefresh={refresh}
            onNavigate={() => setTab('conflicts')}
            reloadToken={reloadToken}
          />
        )}
        {tab === 'conflicts' && canManage && (
          <ConflictsPage
            month={month}
            version={version}
            reloadToken={reloadToken}
            onNavigate={() => setTab('roster')}
          />
        )}
        {tab === 'leave' && <LeavePage month={month} reloadToken={reloadToken} />}
        {tab === 'master' && <MasterDataPage />}
      </main>

      {passwordOpen && (
        <ChangePasswordDialog
          onClose={() => setPasswordOpen(false)}
          onChanged={() => {
            setPasswordOpen(false)
            setNotice({ kind: 'ok', text: 'Password updated.' })
          }}
        />
      )}
    </div>
  )
}
