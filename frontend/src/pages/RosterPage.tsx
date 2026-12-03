import { useCallback, useEffect, useMemo, useState } from 'react'
import { ApiError, api, downloadFile, errorMessage } from '../api/client'
import type {
  CellEditResult,
  CellRow,
  ConflictDto,
  ConflictReport,
  CoverageReport,
  CoverageSummary,
  EmployeeRow,
  MasterData,
  OffSwapResult,
  RosterSummary,
  RosterView,
  VersionDiff,
} from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { EditCellDialog } from '../components/EditCellDialog'
import { Banner, EmptyState } from '../components/Feedback'
import { RosterGrid } from '../components/RosterGrid'
import { formatDateTime, formatDay, monthLabel } from '../lib/format'
import { buildEmployeeRows, buildProcessRows, toCoverageDays } from '../roster/rows'
import type { ViewMode } from '../roster/rows'

interface RosterPageProps {
  month: string
  version: number | null
  versions: RosterSummary[]
  onSelectVersion: (version: number) => void
  onRefresh: () => void
  onNavigate: (tab: 'conflicts') => void
  onOpenRules: () => void
  reloadToken: number
}

type Period = 'month' | 'week'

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
  { tone: 'relief', label: 'Relief (temporary)' },
  { tone: 'off', label: 'Weekly off' },
  { tone: 'leave', label: 'Leave' },
  { tone: 'unavailable', label: 'Unavailable' },
  { tone: 'closed', label: 'Closed (rest)' },
  { tone: 'idle', label: 'Available, unused' },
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

function mergeCells(existing: CellRow[], changed: CellRow[]): CellRow[] {
  const keys = new Set(changed.map((cell) => `${cell.employeeId}:${cell.day}`))
  return [
    ...existing.filter((cell) => !keys.has(`${cell.employeeId}:${cell.day}`)),
    ...changed,
  ]
}

export function RosterPage({
  month,
  version,
  versions,
  onSelectVersion,
  onRefresh,
  onNavigate,
  onOpenRules,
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
  const [period, setPeriod] = useState<Period>('month')
  const [weekStart, setWeekStart] = useState(0)
  const [diff, setDiff] = useState<VersionDiff | null>(null)
  const [query, setQuery] = useState('')

  useEffect(() => {
    setPeriod('month')
    setWeekStart(0)
  }, [month])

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

  /** Free-text filter so a manager can find a person by name, code, pod or brand. */
  const filteredView = useMemo(() => {
    if (!view) {
      return null
    }
    const text = query.trim().toLowerCase()
    if (!text) {
      return view
    }
    return {
      ...view,
      employees: view.employees.filter((employee) =>
        [
          employee.fullName,
          employee.code,
          employee.roleTitle,
          employee.podName,
          employee.brands,
        ]
          .filter(Boolean)
          .some((value) => value!.toLowerCase().includes(text)),
      ),
    }
  }, [view, query])

  const built = useMemo(() => {
    if (!filteredView) {
      return null
    }
    if (mode === 'brand' || mode === 'process') {
      return buildProcessRows({ view: filteredView, coverage, mode })
    }
    return buildEmployeeRows({
      view: filteredView,
      mode,
      employeeId: mode === 'employee' ? selectedEmployee : null,
      canEdit: canEditEmployee,
    })
  }, [filteredView, coverage, mode, selectedEmployee, canEditEmployee])

  /** Indexes of the days currently on screen: the whole month, or one week of it. */
  const dayIndexes = useMemo(() => {
    if (!view) {
      return []
    }
    if (period === 'month') {
      return view.days.map((_, index) => index)
    }
    const maxStart = Math.max(0, view.days.length - 7)
    const start = Math.min(Math.max(0, weekStart), maxStart)
    return Array.from({ length: Math.min(7, view.days.length - start) }, (_, offset) => start + offset)
  }, [view, period, weekStart])

  const visibleDays = useMemo(
    () => (view ? dayIndexes.map((index) => view.days[index]) : []),
    [view, dayIndexes],
  )

  /** Rows carry a cell per day; slice them to the days the period control selected. */
  const visibleBuilt = useMemo(() => {
    if (!built || !view || dayIndexes.length === view.days.length) {
      return built
    }
    return {
      ...built,
      rows: built.rows.map((row) => ({
        ...row,
        cells: dayIndexes.map((index) => row.cells[index]),
      })),
    }
  }, [built, view, dayIndexes])

  const footer = useMemo(() => {
    if (!view) {
      return null
    }
    const full = toCoverageDays(view.days, coverage)
    return full ? dayIndexes.map((index) => full[index]) : null
  }, [view, coverage, dayIndexes])

  const holidayMap = useMemo(() => {
    const map: Record<string, string> = {}
    for (const holiday of masterData?.holidays ?? []) {
      map[holiday.day] = map[holiday.day] ? `${map[holiday.day]} / ${holiday.name}` : holiday.name
    }
    return map
  }, [masterData])

  const visibleHolidays = useMemo(
    () => visibleDays.filter((day) => holidayMap[day]).map((day) => ({ day, name: holidayMap[day] })),
    [visibleDays, holidayMap],
  )

  const maxWeekStart = view ? Math.max(0, view.days.length - 7) : 0
  const weekIndex = Math.max(0, dayIndexes[0] ?? 0)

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
    let reason: string | undefined
    if (acknowledgeGaps) {
      const entered = window.prompt(
        'Publishing with uncovered slots needs a written reason for the audit log. Why is this shortfall acceptable?',
      )
      if (!entered?.trim()) {
        setNotice({
          kind: 'warn',
          text: 'A written reason is required to publish a roster with coverage gaps.',
        })
        return
      }
      reason = entered.trim()
    } else {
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
      await api.publish(month, view.version, acknowledgeGaps, reason)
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

  async function repair() {
    if (!view) {
      return
    }
    const reason = window.prompt(
      `Repair version ${view.version} for ${month}? Locked cells are kept and only affected people are re-solved. Optional reason for the audit log:`,
      '',
    )
    if (reason == null) {
      return
    }
    setBusy(true)
    setNotice(null)
    try {
      const result = await api.repair(month, view.version, reason.trim() || undefined)
      setDiff(result.diff)
      setNotice({
        kind: 'ok',
        text: `Repaired v${result.diff.beforeVersion} into v${result.diff.afterVersion}: ${result.diff.changedCells} cell(s) changed.`,
      })
      onSelectVersion(result.roster.version)
      onRefresh()
    } catch (cause) {
      setNotice({ kind: 'error', text: errorMessage(cause) })
    } finally {
      setBusy(false)
    }
  }

  async function showDiff() {
    if (!view) {
      return
    }
    const previous = [...versions]
      .filter((entry) => entry.version < view.version)
      .sort((a, b) => b.version - a.version)[0]
    if (!previous) {
      setNotice({ kind: 'info', text: 'There is no earlier version to compare against.' })
      return
    }
    setBusy(true)
    try {
      setDiff(await api.diff(month, previous.version, view.version))
    } catch (cause) {
      setNotice({ kind: 'error', text: errorMessage(cause) })
    } finally {
      setBusy(false)
    }
  }

  async function exportExcel() {
    if (!view) {
      return
    }
    try {
      await downloadFile(
        api.exportXlsxUrl(month, view.version),
        `roster-${month}-v${view.version}.xlsx`,
        'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      )
    } catch (cause) {
      setNotice({ kind: 'error', text: errorMessage(cause) })
    }
  }

  async function exportCsv() {
    if (!view) {
      return
    }
    try {
      await downloadFile(
        api.exportCsvUrl(month, view.version),
        `roster-${month}-v${view.version}.csv`,
        'text/csv',
      )
    } catch (cause) {
      setNotice({ kind: 'error', text: errorMessage(cause) })
    }
  }

  function applySaved(
    cells: CellRow[],
    coverage: CoverageSummary,
    rowVersion: number,
    conflicts: ConflictDto[],
    message: string,
  ) {
    setView((previous) =>
      previous
        ? {
            ...previous,
            cells: mergeCells(previous.cells, cells),
            coverage,
            rowVersion,
          }
        : previous,
    )
    setEditTarget(null)
    const blockers = conflicts.filter((conflict) => conflict.blocker).length
    if (blockers > 0) {
      setNotice({
        kind: 'warn',
        text: `${message}, but this leaves ${blockers} blocking conflict${blockers === 1 ? '' : 's'}. The roster cannot be published until they are resolved.`,
      })
    } else if (conflicts.length > 0) {
      setNotice({
        kind: 'warn',
        text: `${message} with ${conflicts.length} conflict${conflicts.length === 1 ? '' : 's'} reported.`,
      })
    } else {
      setNotice({ kind: 'ok', text: message })
    }
    if (view) {
      api
        .coverage(month, view.version)
        .then(setCoverage)
        .catch(() => undefined)
    }
  }

  function handleSaved(result: CellEditResult) {
    applySaved([result.cell], result.coverage, result.rowVersion, result.conflicts, 'Cell updated')
  }

  function handleOffSwap(result: OffSwapResult) {
    applySaved(
      result.cells,
      result.coverage,
      result.rowVersion,
      result.conflicts,
      'Weekly off moved',
    )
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
          <button type="button" className="btn ghost" onClick={() => void exportExcel()}>
            Export Excel
          </button>
          <button type="button" className="btn ghost" onClick={() => void exportCsv()}>
            CSV
          </button>
          <button type="button" className="btn ghost" onClick={onOpenRules}>
            Rules
          </button>
          {canAdmin && (
            <button type="button" className="btn ghost" onClick={generate} disabled={busy}>
              Generate
            </button>
          )}
          {canManage && versions.length > 1 && (
            <button type="button" className="btn ghost" onClick={() => void showDiff()} disabled={busy}>
              Compare
            </button>
          )}
          {canAdmin && view.status === 'DRAFT' && (
            <button type="button" className="btn ghost" onClick={() => void repair()} disabled={busy}>
              Repair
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

      <details className="help-panel">
        <summary>How to read this roster</summary>
        <div className="help-grid">
          <div>
            <strong>Rows</strong>
            <p>
              Each row is one person. Under the name you see their employee code, role, pod and
              the brand(s) they are assigned to. Use <em>Find</em> to search any of those.
            </p>
          </div>
          <div>
            <strong>Cells</strong>
            <p>
              A process code (CS, ACC, NDR, …) means the person works that process that day.
              Relief and multi-brand people also show the brand, for example{' '}
              <code>AUR·CS*</code> (relief) or <code>NOV·ACC</code>.{' '}
              <span className="chip">OFF</span> is a weekly off, <span className="chip">LV</span>{' '}
              is leave, <span className="chip">PH</span> is a public holiday and a dot means the
              client calendar is closed.
            </p>
          </div>
          <div>
            <strong>Required vs covered</strong>
            <p>
              Required is the sum of minimum headcount across the active brand-processes open
              that day. Covered is the number of people actually assigned. Deficit is
              required minus covered — a real capacity shortfall, not a display error.
            </p>
          </div>
          <div>
            <strong>Weekends</strong>
            <p>
              Saturday and Sunday use a lower off cap (default 20% instead of 30%) because most
              D2C brands are busiest then. A brand that is closed on Sunday shows a dash, not a
              gap, because it has no demand that day.
            </p>
          </div>
        </div>
      </details>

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

      {diff && (
        <section className="diff-panel" aria-label="Version differences">
          <div className="coverage-panel-head">
            <h2>
              Version diff · v{diff.beforeVersion} → v{diff.afterVersion}
            </h2>
            <button type="button" className="link-button" onClick={() => setDiff(null)}>
              Close
            </button>
          </div>
          <ul className="diff-summary">
            {diff.summary.map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ul>
          <div className="diff-coverage">
            <span>
              Before: {diff.beforeCoverage.covered}/{diff.beforeCoverage.required} covered,{' '}
              {diff.beforeCoverage.deficit} short
            </span>
            <span>
              After: {diff.afterCoverage.covered}/{diff.afterCoverage.required} covered,{' '}
              {diff.afterCoverage.deficit} short
            </span>
            <span>
              {diff.afterConflicts.blockers} blocker(s), {diff.afterConflicts.high} high,{' '}
              {diff.afterConflicts.medium} medium
            </span>
          </div>
          {diff.changes.length === 0 ? (
            <p className="muted">No cells changed between these versions.</p>
          ) : (
            <div className="diff-table-wrap">
              <table className="diff-table">
                <thead>
                  <tr>
                    <th scope="col">Day</th>
                    <th scope="col">Employee</th>
                    <th scope="col">Change</th>
                    <th scope="col">Before</th>
                    <th scope="col">After</th>
                  </tr>
                </thead>
                <tbody>
                  {diff.changes.slice(0, 200).map((change) => (
                    <tr key={`${change.employeeId}-${change.day}`}>
                      <td>{formatDay(change.day)}</td>
                      <td>{change.employeeName ?? `Employee ${change.employeeId}`}</td>
                      <td>
                        <span className="chip">{change.change.replace('_', ' ')}</span>
                      </td>
                      <td>
                        {change.beforeStatus ?? '—'}
                        {change.beforeBrandProcessId != null
                          ? ` · bp${change.beforeBrandProcessId}`
                          : ''}
                      </td>
                      <td>
                        {change.afterStatus ?? '—'}
                        {change.afterBrandProcessId != null
                          ? ` · bp${change.afterBrandProcessId}`
                          : ''}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {diff.changes.length > 200 && (
                <p className="muted">
                  Showing the first 200 of {diff.changes.length} changed cells.
                </p>
              )}
            </div>
          )}
        </section>
      )}

      {visibleHolidays.length > 0 && (
        <div className="holiday-strip">
          <span>Public holidays this period:</span>
          {visibleHolidays.map((holiday) => (
            <span key={holiday.day} className="chip">
              {formatDay(holiday.day)} · {holiday.name}
            </span>
          ))}
        </div>
      )}

      {view.coverage && (
        <section className="coverage-panel" aria-label="Coverage summary">
          <div className="coverage-panel-head">
            <h2>Coverage</h2>
            <span>
              {view.coverage.covered} of {view.coverage.required} required person-days covered
              {view.coverage.required > 0
                ? ` (${Math.round((view.coverage.covered / view.coverage.required) * 100)}%)`
                : ''}
            </span>
          </div>
          <div className="coverage-bar">
            <span
              className={view.coverage.deficit > 0 ? 'bad' : ''}
              style={{
                width: `${
                  view.coverage.required > 0
                    ? Math.min(100, Math.round((view.coverage.covered / view.coverage.required) * 100))
                    : 100
                }%`,
              }}
            />
          </div>
          <div className="coverage-stats">
            <div className="coverage-stat">
              <span>Required</span>
              <strong>{view.coverage.required}</strong>
            </div>
            <div className="coverage-stat good">
              <span>Covered</span>
              <strong>{view.coverage.covered}</strong>
            </div>
            <div className={`coverage-stat${view.coverage.deficit > 0 ? ' bad' : ' good'}`}>
              <span>Deficit</span>
              <strong>{view.coverage.deficit}</strong>
            </div>
            <div className="coverage-stat">
              <span>Gap days</span>
              <strong>{view.coverage.gapDays}</strong>
            </div>
            <div className="coverage-stat">
              <span>Open slots</span>
              <strong>{view.coverage.openSlots}</strong>
            </div>
          </div>
          <p className="coverage-note">
            Required counts only active brand-processes that are open that day. A brand-process
            marked “Not bought” in Master data adds no demand. Deficit is people missing, not
            rows — 9 covered against 11 required means 2 real gaps.
          </p>
          {coverage && coverage.byBrandProcess.some((row) => row.deficit > 0) && (
            <div className="gap-breakdown">
              <h3>Structural coverage gaps</h3>
              <p className="muted">
                These are capacity gaps: after leave, weekly offs and closed days, not enough
                qualified people remain. Fixable scheduling violations (rest, double-booking,
                a missed FIXED off) are listed under Conflicts and block publishing.
              </p>
              <div className="gap-table">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th scope="col">Brand / process</th>
                      <th scope="col">Required</th>
                      <th scope="col">Covered</th>
                      <th scope="col">Short</th>
                      <th scope="col">Gap days</th>
                    </tr>
                  </thead>
                  <tbody>
                    {[...coverage.byBrandProcess]
                      .filter((row) => row.deficit > 0)
                      .sort((a, b) => b.deficit - a.deficit)
                      .slice(0, 8)
                      .map((row) => (
                        <tr key={row.brandProcessId}>
                          <td>{row.label}</td>
                          <td>{row.required}</td>
                          <td>{row.covered}</td>
                          <td className={row.deficit > 0 ? 'foot-bad' : ''}>{row.deficit}</td>
                          <td>{row.gapDays}</td>
                        </tr>
                      ))}
                  </tbody>
                </table>
              </div>
              <p className="muted">
                A single-resource brand cannot be covered on its owner’s weekly off. The fix is
                cross-training or a bench assignment for that brand, not a looser schedule.
              </p>
            </div>
          )}
        </section>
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

        <div className="period-tools">
          <div className="segmented" role="tablist" aria-label="Period">
            <button
              type="button"
              role="tab"
              aria-selected={period === 'month'}
              className={`segment${period === 'month' ? ' active' : ''}`}
              onClick={() => setPeriod('month')}
            >
              Month
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={period === 'week'}
              className={`segment${period === 'week' ? ' active' : ''}`}
              onClick={() => setPeriod('week')}
            >
              Week
            </button>
          </div>
          {period === 'week' && visibleDays.length > 0 && (
            <div className="week-nav">
              <button
                type="button"
                aria-label="Previous week"
                disabled={weekIndex <= 0}
                onClick={() => setWeekStart(Math.max(0, weekIndex - 7))}
              >
                ‹
              </button>
              <span>
                {formatDay(visibleDays[0])} – {formatDay(visibleDays[visibleDays.length - 1])}
              </span>
              <button
                type="button"
                aria-label="Next week"
                disabled={weekIndex >= maxWeekStart}
                onClick={() => setWeekStart(Math.min(maxWeekStart, weekIndex + 7))}
              >
                ›
              </button>
            </div>
          )}
        </div>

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

        {mode !== 'brand' && mode !== 'process' && (
          <label className="inline-field search-field">
            <span>Find</span>
            <input
              type="search"
              value={query}
              placeholder="Name, code, pod or brand"
              onChange={(event) => setQuery(event.target.value)}
            />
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

      {visibleBuilt && (
        <RosterGrid
          days={visibleDays}
          groups={visibleBuilt.groups}
          rows={visibleBuilt.rows}
          coverage={footer}
          holidays={holidayMap}
          rowHeader={visibleBuilt.rowHeader}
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
          onOffSwap={handleOffSwap}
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
