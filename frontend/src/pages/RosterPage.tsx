import { useCallback, useEffect, useMemo, useState } from 'react'
import { ApiError, api, downloadCsv, errorMessage } from '../api/client'
import type {
  CellEditResult,
  ConflictReport,
  CoverageReport,
  EmployeeRow,
  MasterData,
  RosterSummary,
  RosterView,
} from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { EditCellDialog } from '../components/EditCellDialog'
import { Banner, EmptyState } from '../components/Feedback'
import { RosterGrid } from '../components/RosterGrid'
import { formatDateTime, monthLabel } from '../lib/format'
import { buildEmployeeRows, buildProcessRows, toCoverageDays } from '../roster/rows'
import type { ViewMode } from '../roster/rows'

interface RosterPageProps {
  month: string
  version: number | null
  versions: RosterSummary[]
  onSelectVersion: (version: number) => void
  onRefresh: () => void
  onNavigate: (tab: 'conflicts') => void
  reloadToken: number
}

interface Notice {
  kind: 'ok' | 'warn' | 'error' | 'info'
  text: string
}

const VIEW_TABS: Array<{ id: ViewMode; label: string }> = [
  { id: 'company', label: 'Company' },
  { id: 'pod', label: 'Pod' },
  { id: 'brand', label: 'Brand' },
  { id: 'process', label: 'Process' },
  { id: 'employee', label: 'Employee' },
]

/** An employee only ever has one row, so the grouping views would be empty noise. */
const EMPLOYEE_VIEW_TABS = VIEW_TABS.filter((tab) => tab.id === 'employee')

const LEGEND = [
  { tone: 'working', label: 'Working' },
  { tone: 'off', label: 'Weekly off' },
  { tone: 'leave', label: 'Leave' },
  { tone: 'unavailable', label: 'Unavailable' },
  { tone: 'gap', label: 'Coverage gap' },
]

const COVERAGE_CONFLICT_TYPES = new Set(['UNCOVERED_SLOT', 'UNDER_MIN_HEADCOUNT'])

/** Hard-rule violations can never be published past; coverage gaps can be accepted. */
function hardBlockers(report: ConflictReport | null) {
  return report?.conflicts.filter(
    (conflict) => conflict.blocker && !COVERAGE_CONFLICT_TYPES.has(conflict.type),
  ).length ?? 0
}

function coverageBlockers(report: ConflictReport | null) {
  return report?.conflicts.filter(
    (conflict) => conflict.blocker && COVERAGE_CONFLICT_TYPES.has(conflict.type),
  ).length ?? 0
}

function applyEdit(view: RosterView, result: CellEditResult): RosterView {
  const cells = view.cells.filter(
    (cell) => !(cell.employeeId === result.cell.employeeId && cell.day === result.cell.day),
  )
  cells.push(result.cell)
  return {
    ...view,
    cells,
    rowVersion: result.rowVersion,
    coverage: result.coverage,
  }
}

export function RosterPage({
  month,
  version,
  versions,
  onSelectVersion,
  onRefresh,
  onNavigate,
  reloadToken,
}: RosterPageProps) {
  const { me } = useAuth()
  const canManage = me?.role === 'ADMIN' || me?.role === 'POD_LEAD'
  const canAdmin = me?.role === 'ADMIN'
  const viewTabs = me?.role === 'EMPLOYEE' ? EMPLOYEE_VIEW_TABS : VIEW_TABS

  const [view, setView] = useState<RosterView | null>(null)
  const [coverage, setCoverage] = useState<CoverageReport | null>(null)
  const [masterData, setMasterData] = useState<MasterData | null>(null)
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [mode, setMode] = useState<ViewMode>(me?.role === 'EMPLOYEE' ? 'employee' : 'company')
  const [selectedEmployee, setSelectedEmployee] = useState<number | null>(me?.employeeId ?? null)
  const [editTarget, setEditTarget] = useState<{ employee: EmployeeRow; day: string } | null>(null)
  const [notice, setNotice] = useState<Notice | null>(null)
  const [blocked, setBlocked] = useState<ConflictReport | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    let cancelled = false
    api
      .masterData()
      .then((data) => {
        if (!cancelled) {
          setMasterData(data)
        }
      })
      .catch(() => {
        if (!cancelled) {
          setMasterData(null)
        }
      })
    return () => {
      cancelled = true
    }
  }, [])

  const load = useCallback(async () => {
    setLoading(true)
    setLoadError(null)
    try {
      const nextView = await api.getRoster(month, version)
      setView(nextView)
      if (canManage) {
        try {
          setCoverage(await api.coverage(month, nextView.version))
        } catch {
          setCoverage(null)
        }
      } else {
        setCoverage(null)
      }
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 404) {
        setView(null)
        setCoverage(null)
      } else {
        setLoadError(errorMessage(cause))
      }
    } finally {
      setLoading(false)
    }
  }, [month, version, canManage])

  useEffect(() => {
    void load()
  }, [load, reloadToken])

  useEffect(() => {
    if (!view) {
      return
    }
    setSelectedEmployee((previous) => {
      if (previous != null && view.employees.some((employee) => employee.id === previous)) {
        return previous
      }
      return me?.employeeId ?? view.employees[0]?.id ?? null
    })
  }, [view, me?.employeeId])

  const canEditEmployee = useCallback(
    (employee: EmployeeRow): boolean => {
      if (!view || view.status !== 'DRAFT') {
        return false
      }
      if (me?.role === 'ADMIN') {
        return true
      }
      return (
        me?.role === 'POD_LEAD' && me.podId != null && me.podId === employee.podId
      )
    },
    [view, me],
  )

  const built = useMemo(() => {
    if (!view) {
      return null
    }
    if (mode === 'brand' || mode === 'process') {
      return buildProcessRows({ view, coverage, mode })
    }
    return buildEmployeeRows({
      view,
      mode,
      employeeId: mode === 'employee' ? selectedEmployee : null,
      canEdit: canEditEmployee,
    })
  }, [view, coverage, mode, selectedEmployee, canEditEmployee])

  const footer = useMemo(
    () => (view ? toCoverageDays(view.days, coverage) : null),
    [view, coverage],
  )

  async function generate() {
    const confirmed = window.confirm(
      `Generate a new roster version for ${month}? It is built from the current master data and approved leave.`,
    )
    if (!confirmed) {
      return
    }
    setBusy(true)
    setNotice(null)
    try {
      const result = await api.generate(month)
      setNotice({
        kind: 'ok',
        text: `Version ${result.version} generated: ${result.dayRows} day rows, ${result.coverageRows} coverage rows, score ${result.score}, ${result.uncoveredPersonDays} uncovered person-days.`,
      })
      onSelectVersion(result.version)
      onRefresh()
    } catch (cause) {
      setNotice({ kind: 'error', text: errorMessage(cause) })
    } finally {
      setBusy(false)
    }
  }

  async function publish(acknowledgeGaps = false) {
    if (!view) {
      return
    }
    if (!acknowledgeGaps) {
      const confirmed = window.confirm(
        `Publish version ${view.version} for ${month}? Published rosters become read-only.`,
      )
      if (!confirmed) {
        return
      }
    }
    setBusy(true)
    setNotice(null)
    setBlocked(null)
    try {
      await api.publish(month, view.version, acknowledgeGaps)
      setNotice({ kind: 'ok', text: `Version ${view.version} is published.` })
      onRefresh()
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 422) {
        const report = cause.details as ConflictReport | undefined
        setBlocked(report ?? null)
        setNotice({ kind: 'error', text: cause.detail })
      } else {
        setNotice({ kind: 'error', text: errorMessage(cause) })
      }
    } finally {
      setBusy(false)
    }
  }

  async function exportCsv() {
    if (!view) {
      return
    }
    try {
      await downloadCsv(
        api.exportUrl(month, view.version),
        `roster-${month}-v${view.version}.csv`,
      )
    } catch (cause) {
      setNotice({ kind: 'error', text: errorMessage(cause) })
    }
  }

  function handleSaved(result: CellEditResult) {
    setView((previous) => (previous ? applyEdit(previous, result) : previous))
    setEditTarget(null)
    const blockers = result.conflicts.filter((conflict) => conflict.blocker).length
    if (blockers > 0) {
      setNotice({
        kind: 'warn',
        text: `Saved, but this leaves ${blockers} blocking conflict${blockers === 1 ? '' : 's'}. The roster cannot be published until they are resolved.`,
      })
    } else if (result.conflicts.length > 0) {
      setNotice({
        kind: 'warn',
        text: `Saved with ${result.conflicts.length} conflict${result.conflicts.length === 1 ? '' : 's'} reported.`,
      })
    } else {
      setNotice({ kind: 'ok', text: 'Cell updated.' })
    }
    if (view) {
      api
        .coverage(month, view.version)
        .then(setCoverage)
        .catch(() => undefined)
    }
  }

  if (loading) {
    return <div className="page-loading">Loading roster…</div>
  }

  if (loadError) {
    return (
      <Banner kind="error" onDismiss={() => setLoadError(null)}>
        {loadError}
      </Banner>
    )
  }

  if (!view) {
    return (
      <EmptyState
        title={`No roster for ${monthLabel(month)}`}
        action={
          canAdmin ? (
            <button type="button" className="btn primary" onClick={generate} disabled={busy}>
              {busy ? 'Generating…' : 'Generate this month'}
            </button>
          ) : undefined
        }
      >
        {canAdmin
          ? 'Generate a version to start planning. The engine respects assignments, leave, calendars and weekly-off policy.'
          : 'An administrator has not generated a roster for this month yet.'}
      </EmptyState>
    )
  }

  return (
    <div className="roster-page">
      <div className="page-head">
        <div>
          <h1>Roster · {monthLabel(month)}</h1>
          <div className="meta-row">
            <span className={`chip status-${view.status.toLowerCase()}`}>{view.status}</span>
            <span>Version {view.version}</span>
            {view.score != null && <span>Score {view.score}</span>}
            {view.gapLowerBound != null && <span>Gap lower bound {view.gapLowerBound}</span>}
            <span>Generated {formatDateTime(view.generatedAt)}</span>
            {view.publishedAt && <span>Published {formatDateTime(view.publishedAt)}</span>}
            {view.configDrift && <span className="chip warn">Config drift</span>}
          </div>
        </div>
        <div className="page-actions">
          {versions.length > 0 && (
            <label className="inline-field">
              <span>Version</span>
              <select
                value={version ?? view.version}
                onChange={(event) => onSelectVersion(Number(event.target.value))}
              >
                {versions.map((entry) => (
                  <option key={entry.id} value={entry.version}>
                    v{entry.version} · {entry.status}
                  </option>
                ))}
              </select>
            </label>
          )}
          <button type="button" className="btn ghost" onClick={exportCsv}>
            Export CSV
          </button>
          {canAdmin && (
            <button type="button" className="btn ghost" onClick={generate} disabled={busy}>
              Generate
            </button>
          )}
          {canAdmin && view.status === 'DRAFT' && (
            <button
              type="button"
              className="btn primary"
              onClick={() => void publish()}
              disabled={busy}
            >
              Publish
            </button>
          )}
        </div>
      </div>

      {notice && (
        <Banner kind={notice.kind} onDismiss={() => setNotice(null)}>
          {notice.text}
        </Banner>
      )}

      {blocked && (
        <Banner kind="error" onDismiss={() => setBlocked(null)}>
          {hardBlockers(blocked) > 0 ? (
            <>
              Publish blocked by {hardBlockers(blocked)} hard rule violation
              {hardBlockers(blocked) === 1 ? '' : 's'} - leave, double-booking or a missing
              assignment. These must be fixed before publishing.{' '}
              <button type="button" className="link-button" onClick={() => onNavigate('conflicts')}>
                Review conflicts
              </button>
            </>
          ) : (
            <>
              {coverageBlockers(blocked)} required slot{coverageBlockers(blocked) === 1 ? ' is' : 's are'}{' '}
              uncovered, and demand cannot be met with the people available. You can publish
              while accepting that shortfall; the decision is recorded in the audit log.{' '}
              <button type="button" className="link-button" onClick={() => onNavigate('conflicts')}>
                Review conflicts
              </button>
              {' · '}
              <button
                type="button"
                className="link-button"
                onClick={() => void publish(true)}
                disabled={busy}
              >
                Publish anyway
              </button>
            </>
          )}
        </Banner>
      )}

      {view.coverage && (
        <div className="stat-row">
          <div className="stat">
            <span>Required</span>
            <strong>{view.coverage.required}</strong>
          </div>
          <div className="stat">
            <span>Covered</span>
            <strong>{view.coverage.covered}</strong>
          </div>
          <div className={`stat${view.coverage.deficit > 0 ? ' bad' : ' good'}`}>
            <span>Deficit</span>
            <strong>{view.coverage.deficit}</strong>
          </div>
          <div className="stat">
            <span>Gap days</span>
            <strong>{view.coverage.gapDays}</strong>
          </div>
          <div className="stat">
            <span>Open slots</span>
            <strong>{view.coverage.openSlots}</strong>
          </div>
        </div>
      )}

      <div className="grid-toolbar">
        {viewTabs.length > 1 && (
          <div className="segmented" role="tablist" aria-label="Roster view">
            {viewTabs.map((tab) => (
              <button
                key={tab.id}
                type="button"
                role="tab"
                aria-selected={mode === tab.id}
                className={`segment${mode === tab.id ? ' active' : ''}`}
                onClick={() => setMode(tab.id)}
              >
                {tab.label}
              </button>
            ))}
          </div>
        )}

        {mode === 'employee' && me?.role !== 'EMPLOYEE' && (
          <label className="inline-field">
            <span>Employee</span>
            <select
              value={selectedEmployee ?? ''}
              onChange={(event) => setSelectedEmployee(Number(event.target.value))}
            >
              {view.employees.map((employee) => (
                <option key={employee.id} value={employee.id}>
                  {employee.fullName} · {employee.code}
                </option>
              ))}
            </select>
          </label>
        )}

        <div className="legend">
          {LEGEND.map((entry) => (
            <span key={entry.tone} className="legend-item">
              <i className={`legend-swatch tone-${entry.tone}`} aria-hidden="true" />
              {entry.label}
            </span>
          ))}
        </div>
      </div>

      {built && (
        <RosterGrid
          days={view.days}
          groups={built.groups}
          rows={built.rows}
          coverage={footer}
          rowHeader={built.rowHeader}
          onCellClick={
            mode === 'brand' || mode === 'process'
              ? undefined
              : (row, day) => {
                  const employeeId = Number(row.key.replace('employee-', ''))
                  const employee = view.employees.find((entry) => entry.id === employeeId)
                  if (employee) {
                    setEditTarget({ employee, day })
                  }
                }
          }
          emptyMessage="No employees are rostered in this view."
        />
      )}

      <p className="grid-hint">
        {view.status === 'DRAFT' && (mode === 'company' || mode === 'pod' || mode === 'employee')
          ? 'Click any cell to change a day. Coverage is recalculated and conflicts are re-checked on every save.'
          : mode === 'brand' || mode === 'process'
            ? 'Brand and process views show covered/required per day. Switch to Company or Pod to edit a person.'
            : 'Published rosters are read-only.'}
      </p>

      {editTarget && (
        <EditCellDialog
          month={month}
          view={view}
          masterData={masterData}
          employee={editTarget.employee}
          day={editTarget.day}
          onClose={() => setEditTarget(null)}
          onSaved={handleSaved}
          onStale={() => {
            setEditTarget(null)
            setNotice({
              kind: 'warn',
              text: 'This roster changed elsewhere. Reloading the latest version.',
            })
            onRefresh()
          }}
        />
      )}
    </div>
  )
}
