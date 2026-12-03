import { useCallback, useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import { api } from '../api/client'
import type { RosterSummary } from '../api/types'
import { roleLabel, useAuth } from '../auth/AuthContext'
import { ChangePasswordDialog } from './ChangePasswordDialog'
import { Banner } from './Feedback'
import { RulesDrawer } from './RulesDrawer'
import { AccountsPage } from '../pages/AccountsPage'
import { AvailabilityPage } from '../pages/AvailabilityPage'
import { ConflictsPage } from '../pages/ConflictsPage'
import { DashboardPage } from '../pages/DashboardPage'
import { LeavePage } from '../pages/LeavePage'
import { MasterDataPage } from '../pages/MasterDataPage'
import { RosterPage } from '../pages/RosterPage'
import { monthLabel } from '../lib/format'

type Tab = 'dashboard' | 'roster' | 'conflicts' | 'leave' | 'availability' | 'master' | 'accounts'

interface TabDef {
  id: Tab
  label: string
  icon: ReactNode
  managerOnly?: boolean
  adminOnly?: boolean
}

function CalendarIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
      <rect x="3" y="5" width="18" height="16" rx="2" />
      <path d="M3 10h18M8 3v4M16 3v4" />
    </svg>
  )
}

function AlertIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
      <path d="M12 3 2.5 20h19L12 3Z" />
      <path d="M12 9v5M12 17h.01" />
    </svg>
  )
}

function SunIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
      <circle cx="12" cy="12" r="4" />
      <path d="M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.5 1.5M17.5 17.5 19 19M19 5l-1.5 1.5M6.5 17.5 5 19" />
    </svg>
  )
}

function DatabaseIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
      <ellipse cx="12" cy="5" rx="8" ry="3" />
      <path d="M4 5v6c0 1.7 3.6 3 8 3s8-1.3 8-3V5M4 11v6c0 1.7 3.6 3 8 3s8-1.3 8-3v-6" />
    </svg>
  )
}

function ClockIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
      <circle cx="12" cy="12" r="9" />
      <path d="M12 7v5l3 2" />
    </svg>
  )
}

function UsersIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
      <circle cx="9" cy="8" r="3.5" />
      <path d="M2.5 20a6.5 6.5 0 0 1 13 0M16 5.5a3 3 0 0 1 0 5.8M17.5 20a5.5 5.5 0 0 0-2-4.3" />
    </svg>
  )
}

function GaugeIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
      <path d="M4 18a8 8 0 1 1 16 0" />
      <path d="M12 14 16 9" />
      <circle cx="12" cy="14" r="1.5" />
    </svg>
  )
}

const TABS: TabDef[] = [
  { id: 'dashboard', label: 'Summary', icon: <GaugeIcon />, adminOnly: true },
  { id: 'roster', label: 'Roster', icon: <CalendarIcon /> },
  { id: 'conflicts', label: 'Conflicts', icon: <AlertIcon />, managerOnly: true },
  { id: 'leave', label: 'Leave', icon: <SunIcon /> },
  { id: 'availability', label: 'Availability', icon: <ClockIcon /> },
  { id: 'master', label: 'Master data', icon: <DatabaseIcon /> },
  { id: 'accounts', label: 'Accounts', icon: <UsersIcon />, adminOnly: true },
]

function currentMonth(): string {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
}

export function Shell() {
  const { me, logout } = useAuth()
  const canManage = me?.role === 'ADMIN' || me?.role === 'POD_LEAD'

  // Administrators land on the summary; the grid is one click away. Other roles go
  // straight to the roster they are allowed to see.
  const [tab, setTab] = useState<Tab>(me?.role === 'ADMIN' ? 'dashboard' : 'roster')
  const [month, setMonth] = useState(currentMonth)
  const [monthResolved, setMonthResolved] = useState(false)
  const [versions, setVersions] = useState<RosterSummary[]>([])
  const [version, setVersion] = useState<number | null>(null)
  const [reloadToken, setReloadToken] = useState(0)
  const [passwordOpen, setPasswordOpen] = useState(false)
  const [rulesOpen, setRulesOpen] = useState(false)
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
        if (!cancelled) {
          if (list.length > 0) {
            setMonth(list[0].month)
          }
          setMonthResolved(true)
        }
      })
      .catch(() => {
        if (!cancelled) {
          setMonthResolved(true)
        }
      })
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

  const visibleTabs = TABS.filter(
    (entry) =>
      (!entry.managerOnly || canManage) &&
      (!entry.adminOnly || me?.role === 'ADMIN'),
  )
  const activeTab = visibleTabs.find((entry) => entry.id === tab) ?? visibleTabs[0]

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true">
            SR
          </span>
          <div>
            <strong>Smart Roster</strong>
            <span>Datastraw</span>
          </div>
        </div>

        <nav className="sidebar-nav" aria-label="Sections">
          {visibleTabs.map((entry) => (
            <button
              key={entry.id}
              type="button"
              className={`sidebar-link${tab === entry.id ? ' active' : ''}`}
              aria-current={tab === entry.id ? 'page' : undefined}
              onClick={() => setTab(entry.id)}
            >
              {entry.icon}
              {entry.label}
            </button>
          ))}
        </nav>

        <div className="sidebar-foot">
          <div className="sidebar-user">
            <strong>{me?.displayName ?? me?.email}</strong>
            <span>{roleLabel(me?.role)}</span>
          </div>
          <div className="sidebar-actions">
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
        </div>
      </aside>

      <div className="workspace">
        <header className="topbar">
          <div className="topbar-title">
            <h1>{activeTab?.label}</h1>
            <span>{monthLabel(month)}</span>
          </div>
          <div className="topbar-actions">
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
            <button type="button" className="btn ghost small" onClick={() => setRulesOpen(true)}>
              Rules
            </button>
          </div>
        </header>

        <main className="app-main">
          {notice && (
            <Banner kind={notice.kind} onDismiss={() => setNotice(null)}>
              {notice.text}
            </Banner>
          )}

          {!monthResolved && (
            <div className="page-loading">Loading workspace…</div>
          )}
          {monthResolved && tab === 'dashboard' && me?.role === 'ADMIN' && (
            <DashboardPage
              month={month}
              version={version}
              reloadToken={reloadToken}
              onNavigate={(next) => setTab(next)}
            />
          )}
          {tab === 'roster' && (
            <RosterPage
              month={month}
              version={version}
              versions={versions}
              onSelectVersion={selectVersion}
              onRefresh={refresh}
              onNavigate={() => setTab('conflicts')}
              onOpenRules={() => setRulesOpen(true)}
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
          {tab === 'availability' && (
            <AvailabilityPage month={month} reloadToken={reloadToken} />
          )}
          {tab === 'master' && <MasterDataPage />}
          {tab === 'accounts' && me?.role === 'ADMIN' && <AccountsPage />}
        </main>
      </div>

      {rulesOpen && <RulesDrawer onClose={() => setRulesOpen(false)} />}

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
