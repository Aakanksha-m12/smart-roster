import { useCallback, useEffect, useState } from 'react'
import { api, errorMessage } from '../api/client'
import type { LeaveImpact, LeaveRow } from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { Banner, EmptyState } from '../components/Feedback'
import { Modal } from '../components/Modal'
import { formatRange, titleCase } from '../lib/format'

interface LeavePageProps {
  month: string
  reloadToken: number
}

interface Decision {
  leave: LeaveRow
  decision: 'APPROVED' | 'REJECTED'
}

export function LeavePage({ month, reloadToken }: LeavePageProps) {
  const { me } = useAuth()
  const canManage = me?.role === 'ADMIN' || me?.role === 'POD_LEAD'

  const [leaves, setLeaves] = useState<LeaveRow[]>([])
  const [impact, setImpact] = useState<LeaveImpact | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<{ kind: 'ok' | 'warn' | 'error'; text: string } | null>(
    null,
  )
  const [target, setTarget] = useState<Decision | null>(null)
  const [note, setNote] = useState('')
  const [saving, setSaving] = useState(false)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      setLeaves(await api.leave(month))
      if (canManage) {
        try {
          setImpact(await api.leaveImpact(month))
        } catch {
          setImpact(null)
        }
      } else {
        setImpact(null)
      }
    } catch (cause) {
      setError(errorMessage(cause))
    } finally {
      setLoading(false)
    }
  }, [month, canManage])

  useEffect(() => {
    void load()
  }, [load, reloadToken])

  async function decide() {
    if (!target) {
      return
    }
    setSaving(true)
    try {
      const result = await api.decideLeave(target.leave.id, target.decision, note)
      setNotice(
        result.regenerationRecommended
          ? {
              kind: 'warn',
              text: `Leave ${target.decision.toLowerCase()}. A roster already overlaps these dates, so regenerate the affected month to use the freed or lost capacity.`,
            }
          : { kind: 'ok', text: `Leave ${target.decision.toLowerCase()}.` },
      )
      setTarget(null)
      setNote('')
      await load()
    } catch (cause) {
      setNotice({ kind: 'error', text: errorMessage(cause) })
    } finally {
      setSaving(false)
    }
  }

  if (loading) {
    return <div className="page-loading">Loading leave…</div>
  }

  if (error) {
    return (
      <Banner kind="error" onDismiss={() => setError(null)}>
        {error}
      </Banner>
    )
  }

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>Leave · {month}</h1>
          <div className="meta-row">
            <span>{leaves.length} requests overlap this month</span>
            {canManage && impact && (
              <span>
                {impact.approvedPersonDays} approved / {impact.pendingPersonDays} pending
                person-days
              </span>
            )}
          </div>
        </div>
        <div className="page-actions">
          <button type="button" className="btn ghost" onClick={() => void load()}>
            Refresh
          </button>
        </div>
      </div>

      {notice && (
        <Banner kind={notice.kind} onDismiss={() => setNotice(null)}>
          {notice.text}
        </Banner>
      )}

      {canManage && impact && (
        <div className="stat-row">
          <div className="stat">
            <span>Approved person-days</span>
            <strong>{impact.approvedPersonDays}</strong>
          </div>
          <div className="stat">
            <span>Pending person-days</span>
            <strong>{impact.pendingPersonDays}</strong>
          </div>
          <div className="stat">
            <span>People affected</span>
            <strong>{impact.employees.length}</strong>
          </div>
        </div>
      )}

      {canManage && impact && impact.employees.length > 0 && (
        <details className="panel" open>
          <summary>Impact by employee</summary>
          <div className="table-scroll">
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">Employee</th>
                  <th scope="col">Pod</th>
                  <th scope="col">Approved days</th>
                  <th scope="col">Pending days</th>
                  <th scope="col">Requests</th>
                </tr>
              </thead>
              <tbody>
                {impact.employees.map((employee) => (
                  <tr key={employee.employeeId}>
                    <td>{employee.employeeName ?? `Employee ${employee.employeeId}`}</td>
                    <td>{employee.podName ?? '—'}</td>
                    <td>{employee.approvedDays}</td>
                    <td>{employee.pendingDays}</td>
                    <td className="muted">
                      {employee.requests
                        .map((request) => `${request.leaveType} ${request.fromDate}`)
                        .join(', ')}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </details>
      )}

      {leaves.length === 0 ? (
        <EmptyState title="No leave in this month">
          Requests that overlap {month} will appear here. Only approved leave reduces capacity.
        </EmptyState>
      ) : (
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Employee</th>
                <th scope="col">Pod</th>
                <th scope="col">Type</th>
                <th scope="col">Dates</th>
                <th scope="col">Status</th>
                <th scope="col">Reason</th>
                <th scope="col">Decision</th>
                {canManage && <th scope="col">Actions</th>}
              </tr>
            </thead>
            <tbody>
              {leaves.map((leave) => (
                <tr key={leave.id}>
                  <td>{leave.employeeName ?? `Employee ${leave.employeeId}`}</td>
                  <td>{leave.podName ?? '—'}</td>
                  <td>{titleCase(leave.leaveType)}</td>
                  <td>{formatRange(leave.fromDate, leave.toDate)}</td>
                  <td>
                    <span className={`chip leave-${leave.status.toLowerCase()}`}>
                      {titleCase(leave.status)}
                    </span>
                  </td>
                  <td className="muted">{leave.reason ?? '—'}</td>
                  <td className="muted">
                    {leave.decisionNote ?? '—'}
                    {leave.overrideBlocker && (
                      <span className="chip warn inline">Overlaps published roster</span>
                    )}
                  </td>
                  {canManage && (
                    <td>
                      {leave.status === 'PENDING' || leave.status === 'ESCALATED' ? (
                        <div className="row-actions">
                          <button
                            type="button"
                            className="btn small"
                            onClick={() => {
                              setTarget({ leave, decision: 'APPROVED' })
                              setNote('')
                            }}
                          >
                            Approve
                          </button>
                          <button
                            type="button"
                            className="btn small danger"
                            onClick={() => {
                              setTarget({ leave, decision: 'REJECTED' })
                              setNote('')
                            }}
                          >
                            Reject
                          </button>
                        </div>
                      ) : (
                        <span className="muted">Decided</span>
                      )}
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {target && (
        <Modal
          title={`${target.decision === 'APPROVED' ? 'Approve' : 'Reject'} leave`}
          subtitle={`${target.leave.employeeName ?? 'Employee'} · ${formatRange(target.leave.fromDate, target.leave.toDate)}`}
          onClose={() => setTarget(null)}
          footer={
            <>
              <button
                type="button"
                className="btn ghost"
                onClick={() => setTarget(null)}
                disabled={saving}
              >
                Cancel
              </button>
              <button
                type="button"
                className={`btn ${target.decision === 'APPROVED' ? 'primary' : 'danger'}`}
                onClick={() => void decide()}
                disabled={saving}
              >
                {saving ? 'Saving…' : target.decision === 'APPROVED' ? 'Approve' : 'Reject'}
              </button>
            </>
          }
        >
          <label className="field">
            <span>Decision note (optional)</span>
            <textarea
              rows={3}
              maxLength={255}
              value={note}
              onChange={(event) => setNote(event.target.value)}
              placeholder="Context for the employee and the audit trail"
            />
          </label>
          {target.decision === 'APPROVED' && (
            <p className="form-hint">
              Approving leave removes this person from the engine's capacity for those days. If a
              roster already exists, you will be told to regenerate it.
            </p>
          )}
        </Modal>
      )}
    </div>
  )
}
