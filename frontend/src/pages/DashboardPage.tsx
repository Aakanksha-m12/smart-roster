import { useEffect, useMemo, useState } from 'react'
import { ApiError, api, errorMessage } from '../api/client'
import type { ConflictReport, CoverageReport, LeaveRow, RosterView } from '../api/types'
import { Banner, EmptyState } from '../components/Feedback'
import { monthLabel } from '../lib/format'

interface DashboardPageProps {
  month: string
  version: number | null
  reloadToken: number
  onNavigate: (tab: 'roster' | 'conflicts' | 'leave') => void
}

const COVERAGE_CONFLICT_TYPES = new Set(['UNCOVERED_SLOT', 'UNDER_MIN_HEADCOUNT'])

function percent(covered: number, required: number): number {
  return required > 0 ? Math.round((covered / required) * 100) : 100
}

/**
 * The first screen an administrator sees.
 *
 * It answers three questions before the grid opens: are we covered, who is waiting for
 * a decision, and which brands cannot be served. Coverage gaps are labelled separately
 * from fixable scheduling violations, so "we are short of people" is never confused with
 * "we scheduled the wrong person".
 */
export function DashboardPage({ month, version, reloadToken, onNavigate }: DashboardPageProps) {
  const [view, setView] = useState<RosterView | null>(null)
  const [coverage, setCoverage] = useState<CoverageReport | null>(null)
  const [conflicts, setConflicts] = useState<ConflictReport | null>(null)
  const [leaves, setLeaves] = useState<LeaveRow[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    setError(null)

    async function load() {
      try {
        const nextView = await api.getRoster(month, version)
        if (cancelled) {
          return
        }
        setView(nextView)
        const [nextCoverage, nextConflicts, nextLeaves] = await Promise.all([
          api.coverage(month, nextView.version).catch(() => null),
          api.conflicts(month, nextView.version).catch(() => null),
          api.leave(month).catch(() => [] as LeaveRow[]),
        ])
        if (cancelled) {
          return
        }
        setCoverage(nextCoverage)
        setConflicts(nextConflicts)
        setLeaves(nextLeaves)
      } catch (cause) {
        if (cancelled) {
          return
        }
        if (cause instanceof ApiError && cause.status === 404) {
          setView(null)
          setCoverage(null)
          setConflicts(null)
          const nextLeaves = await api.leave(month).catch(() => [] as LeaveRow[])
          if (!cancelled) {
            setLeaves(nextLeaves)
          }
        } else {
          setError(errorMessage(cause))
        }
      } finally {
        if (!cancelled) {
          setLoading(false)
        }
      }
    }

    void load()
    return () => {
      cancelled = true
    }
  }, [month, version, reloadToken])

  const structuralGaps = useMemo(
    () =>
      conflicts?.conflicts.filter(
        (conflict) => conflict.blocker && COVERAGE_CONFLICT_TYPES.has(conflict.type),
      ) ?? [],
    [conflicts],
  )

  const fixableBlockers = useMemo(
    () =>
      conflicts?.conflicts.filter(
        (conflict) => conflict.blocker && !COVERAGE_CONFLICT_TYPES.has(conflict.type),
      ) ?? [],
    [conflicts],
  )

  const pendingLeaves = useMemo(
    () => leaves.filter((leave) => leave.status === 'PENDING' || leave.status === 'ESCALATED'),
    [leaves],
  )

  const brandsAtRisk = useMemo(
    () =>
      [...(coverage?.byBrandProcess ?? [])]
        .filter((row) => row.deficit > 0)
        .sort((a, b) => b.deficit - a.deficit),
    [coverage],
  )

  if (loading) {
    return <div className="page-loading">Loading planning summary…</div>
  }

  if (error) {
    return (
      <Banner kind="error" onDismiss={() => setError(null)}>
        {error}
      </Banner>
    )
  }

  if (!view) {
    return (
      <EmptyState
        title={`No roster for ${monthLabel(month)}`}
        action={
          <button type="button" className="btn primary" onClick={() => onNavigate('roster')}>
            Open roster
          </button>
        }
      >
        The summary uses the current roster. Open the roster to generate a version, then come
        back here for the coverage picture.
      </EmptyState>
    )
  }

  const summary = coverage?.summary ?? view.coverage
  const coveragePercent = summary ? percent(summary.covered, summary.required) : 100

  return (
    <div className="dashboard-page">
      <div className="page-head">
        <div>
          <h1>Planning summary · {monthLabel(month)}</h1>
          <div className="meta-row">
            <span className={`chip status-${view.status.toLowerCase()}`}>{view.status}</span>
            <span>Version {view.version}</span>
            {view.configDrift && <span className="chip warn">Config drift</span>}
            <span>{pendingLeaves.length} request(s) waiting</span>
          </div>
        </div>
        <div className="page-actions">
          <button type="button" className="btn ghost" onClick={() => onNavigate('leave')}>
            Pending leave
          </button>
          <button type="button" className="btn ghost" onClick={() => onNavigate('conflicts')}>
            Conflicts
          </button>
          <button type="button" className="btn primary" onClick={() => onNavigate('roster')}>
            Open roster grid
          </button>
        </div>
      </div>

      <section className="dashboard-grid" aria-label="Planning summary">
        <article className={`summary-card${(summary?.deficit ?? 0) > 0 ? ' bad' : ' good'}`}>
          <span className="summary-label">Coverage</span>
          <strong className="summary-value">{coveragePercent}%</strong>
          <span className="summary-detail">
            {summary?.covered ?? 0} of {summary?.required ?? 0} required person-days
          </span>
        </article>
        <article className={`summary-card${(summary?.deficit ?? 0) > 0 ? ' bad' : ' good'}`}>
          <span className="summary-label">Structural gap</span>
          <strong className="summary-value">{summary?.deficit ?? 0}</strong>
          <span className="summary-detail">
            {summary?.gapDays ?? 0} day(s) short. Accept with a written reason or add cover.
          </span>
        </article>
        <article className={`summary-card${pendingLeaves.length > 0 ? ' warn' : ' good'}`}>
          <span className="summary-label">Pending leave</span>
          <strong className="summary-value">{pendingLeaves.length}</strong>
          <span className="summary-detail">Requests waiting for a decision this month.</span>
        </article>
        <article className={`summary-card${brandsAtRisk.length > 0 ? ' warn' : ' good'}`}>
          <span className="summary-label">Brands at risk</span>
          <strong className="summary-value">{brandsAtRisk.length}</strong>
          <span className="summary-detail">Brand-processes with at least one uncovered day.</span>
        </article>
      </section>

      <section className="dashboard-split" aria-label="What needs attention">
        <article className="panel">
          <div className="panel-head">
            <h2>Structural gaps</h2>
            <span className="chip">{structuralGaps.length}</span>
          </div>
          <p className="panel-note">
            Demand is higher than the people available after leave, weekly offs and closed
            days. These are real capacity gaps. Publishing needs an explicit acknowledgement.
          </p>
          {brandsAtRisk.length === 0 ? (
            <p className="muted">No brand-process is short this month.</p>
          ) : (
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">Brand / process</th>
                  <th scope="col">Short</th>
                  <th scope="col">Gap days</th>
                </tr>
              </thead>
              <tbody>
                {brandsAtRisk.slice(0, 6).map((row) => (
                  <tr key={row.brandProcessId}>
                    <td>{row.label}</td>
                    <td className="foot-bad">{row.deficit}</td>
                    <td>{row.gapDays}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </article>

        <article className="panel">
          <div className="panel-head">
            <h2>Fixable scheduling issues</h2>
            <span className={`chip${fixableBlockers.length > 0 ? ' warn' : ''}`}>
              {fixableBlockers.length}
            </span>
          </div>
          <p className="panel-note">
            Rest, leave, double-booking or a missing FIXED off. These block publishing until
            they are fixed; they are not capacity gaps.
          </p>
          {fixableBlockers.length === 0 ? (
            <p className="muted">No hard scheduling violation in this version.</p>
          ) : (
            <ul className="risk-list">
              {fixableBlockers.slice(0, 6).map((conflict, index) => (
                <li key={`${conflict.type}-${conflict.employeeId ?? 'x'}-${index}`}>
                  <strong>{conflict.employeeName ?? conflict.brandProcessLabel ?? conflict.type}</strong>
                  <span>{conflict.message}</span>
                </li>
              ))}
            </ul>
          )}
        </article>
      </section>

      <section className="panel" aria-label="Pending leave requests">
        <div className="panel-head">
          <h2>Pending leave</h2>
          <button type="button" className="link-button" onClick={() => onNavigate('leave')}>
            Decide requests
          </button>
        </div>
        {pendingLeaves.length === 0 ? (
          <p className="muted">No leave request is waiting for a decision this month.</p>
        ) : (
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Employee</th>
                <th scope="col">Type</th>
                <th scope="col">Dates</th>
                <th scope="col">Reason</th>
              </tr>
            </thead>
            <tbody>
              {pendingLeaves.slice(0, 6).map((leave) => (
                <tr key={leave.id}>
                  <td>{leave.employeeName ?? `Employee ${leave.employeeId}`}</td>
                  <td>{leave.leaveType}</td>
                  <td>
                    {leave.fromDate} → {leave.toDate}
                  </td>
                  <td>{leave.reason ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </div>
  )
}
