import { useCallback, useEffect, useState } from 'react'
import { ApiError, api, errorMessage } from '../api/client'
import type { ConflictReport, Severity } from '../api/types'
import { Banner, EmptyState } from '../components/Feedback'
import { formatDay, titleCase } from '../lib/format'

interface ConflictsPageProps {
  month: string
  version: number | null
  reloadToken: number
  onNavigate: (tab: 'roster') => void
}

const SEVERITIES: Array<Severity | 'ALL'> = ['ALL', 'BLOCKER', 'HIGH', 'MEDIUM', 'LOW']

export function ConflictsPage({ month, version, reloadToken, onNavigate }: ConflictsPageProps) {
  const [report, setReport] = useState<ConflictReport | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [filter, setFilter] = useState<Severity | 'ALL'>('ALL')

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      setReport(await api.conflicts(month, version))
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 404) {
        setReport(null)
      } else {
        setError(errorMessage(cause))
      }
    } finally {
      setLoading(false)
    }
  }, [month, version])

  useEffect(() => {
    void load()
  }, [load, reloadToken])

  if (loading) {
    return <div className="page-loading">Re-checking conflicts…</div>
  }

  if (error) {
    return (
      <Banner kind="error" onDismiss={() => setError(null)}>
        {error}
      </Banner>
    )
  }

  if (!report) {
    return (
      <EmptyState
        title="No roster to check"
        action={
          <button type="button" className="btn ghost" onClick={() => onNavigate('roster')}>
            Back to roster
          </button>
        }
      >
        Generate a roster for {month} before checking conflicts.
      </EmptyState>
    )
  }

  const visible =
    filter === 'ALL'
      ? report.conflicts
      : report.conflicts.filter((conflict) => conflict.severity === filter)

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>Conflicts · {month}</h1>
          <div className="meta-row">
            <span>Version {report.version}</span>
            <span>{report.summary.total} findings</span>
            {report.configDrift && <span className="chip warn">Config drift</span>}
          </div>
        </div>
        <div className="page-actions">
          <button type="button" className="btn ghost" onClick={() => void load()}>
            Re-check
          </button>
          <button type="button" className="btn ghost" onClick={() => onNavigate('roster')}>
            Back to roster
          </button>
        </div>
      </div>

      <div className="stat-row">
        <div className={`stat${report.summary.blockers > 0 ? ' bad' : ' good'}`}>
          <span>Blockers</span>
          <strong>{report.summary.blockers}</strong>
        </div>
        <div className="stat">
          <span>High</span>
          <strong>{report.summary.high}</strong>
        </div>
        <div className="stat">
          <span>Medium</span>
          <strong>{report.summary.medium}</strong>
        </div>
        <div className="stat">
          <span>Low</span>
          <strong>{report.summary.low}</strong>
        </div>
      </div>

      {report.configDrift && (
        <Banner kind="warn">
          The master data has changed since this roster was generated, so these conflicts are
          checked against today's rules. Regenerate or fix the affected cells before publishing.
        </Banner>
      )}

      <div className="grid-toolbar">
        <div className="segmented" role="tablist" aria-label="Severity filter">
          {SEVERITIES.map((severity) => (
            <button
              key={severity}
              type="button"
              role="tab"
              aria-selected={filter === severity}
              className={`segment${filter === severity ? ' active' : ''}`}
              onClick={() => setFilter(severity)}
            >
              {severity === 'ALL' ? 'All' : titleCase(severity)}
            </button>
          ))}
        </div>
      </div>

      {visible.length === 0 ? (
        <EmptyState title="Nothing to fix">
          No conflicts at this severity. The roster is internally consistent against the current
          master data.
        </EmptyState>
      ) : (
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Severity</th>
                <th scope="col">Type</th>
                <th scope="col">Day</th>
                <th scope="col">Employee</th>
                <th scope="col">Brand-process</th>
                <th scope="col">What is wrong</th>
                <th scope="col">Suggested action</th>
              </tr>
            </thead>
            <tbody>
              {visible.map((conflict, index) => (
                <tr key={`${conflict.type}-${conflict.day ?? 'x'}-${conflict.employeeId ?? 'x'}-${index}`}>
                  <td>
                    <span className={`chip severity-${conflict.severity.toLowerCase()}`}>
                      {titleCase(conflict.severity)}
                    </span>
                  </td>
                  <td className="mono">{conflict.type}</td>
                  <td>{conflict.day ? formatDay(conflict.day) : '—'}</td>
                  <td>{conflict.employeeName ?? '—'}</td>
                  <td>{conflict.brandProcessLabel ?? '—'}</td>
                  <td>{conflict.message}</td>
                  <td className="muted">{conflict.suggestion ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}
