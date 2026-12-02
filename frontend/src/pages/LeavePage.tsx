import { useCallback, useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { api, errorMessage } from '../api/client'
import type {
  CompOffCredit,
  EmployeeRow,
  LeaveCreateRequest,
  LeaveImpact,
  LeavePreview,
  LeaveRow,
} from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { EntityDialog } from '../components/EntityDialog'
import { Banner, EmptyState } from '../components/Feedback'
import { Modal } from '../components/Modal'
import { formatDay, formatRange, titleCase } from '../lib/format'

interface LeavePageProps {
  month: string
  reloadToken: number
}

interface Decision {
  leave: LeaveRow
  decision: 'APPROVED' | 'REJECTED'
}

interface RequestForm {
  employeeId: string
  leaveType: string
  fromDate: string
  toDate: string
  reason: string
}

const LEAVE_TYPES = ['ANNUAL', 'SICK', 'UNPAID', 'COMP_OFF']

function monthEnd(month: string): string {
  const [year, index] = month.split('-').map(Number)
  if (!year || !index) {
    return `${month}-28`
  }
  const last = new Date(year, index, 0).getDate()
  return `${month}-${String(last).padStart(2, '0')}`
}

function today(): string {
  return new Date().toISOString().slice(0, 10)
}

function emptyRequest(month: string): RequestForm {
  return {
    employeeId: '',
    leaveType: 'ANNUAL',
    fromDate: `${month}-01`,
    toDate: monthEnd(month),
    reason: '',
  }
}

export function LeavePage({ month, reloadToken }: LeavePageProps) {
  const { me } = useAuth()
  const canManage = me?.role === 'ADMIN' || me?.role === 'POD_LEAD'

  const [leaves, setLeaves] = useState<LeaveRow[]>([])
  const [impact, setImpact] = useState<LeaveImpact | null>(null)
  const [employees, setEmployees] = useState<EmployeeRow[]>([])
  const [credits, setCredits] = useState<CompOffCredit[]>([])
  const [creditsError, setCreditsError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<{ kind: 'ok' | 'warn' | 'error'; text: string } | null>(
    null,
  )
  const [target, setTarget] = useState<Decision | null>(null)
  const [note, setNote] = useState('')
  const [saving, setSaving] = useState(false)

  const [requestOpen, setRequestOpen] = useState(false)
  const [requestForm, setRequestForm] = useState<RequestForm>(() => emptyRequest(month))
  const [preview, setPreview] = useState<LeavePreview | null>(null)
  const [previewing, setPreviewing] = useState(false)
  const [requestError, setRequestError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [grantOpen, setGrantOpen] = useState(false)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      setLeaves(await api.leave(month))
      try {
        setCredits(await api.compOffCredits())
        setCreditsError(null)
      } catch (cause) {
        setCredits([])
        setCreditsError(errorMessage(cause))
      }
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

  useEffect(() => {
    let cancelled = false
    api
      .masterData()
      .then((data) => {
        if (!cancelled) {
          setEmployees(data.employees)
        }
      })
      .catch(() => undefined)
    return () => {
      cancelled = true
    }
  }, [reloadToken])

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

  function openRequest() {
    setRequestForm(emptyRequest(month))
    setPreview(null)
    setRequestError(null)
    setRequestOpen(true)
  }

  function buildRequest(): LeaveCreateRequest | null {
    if (!requestForm.fromDate || !requestForm.toDate) {
      setRequestError('Choose both a start and an end date.')
      return null
    }
    if (requestForm.toDate < requestForm.fromDate) {
      setRequestError('The end date cannot be before the start date.')
      return null
    }
    if (canManage && !requestForm.employeeId) {
      setRequestError('Choose an employee.')
      return null
    }
    return {
      employeeId: canManage ? Number(requestForm.employeeId) : null,
      leaveType: requestForm.leaveType,
      fromDate: requestForm.fromDate,
      toDate: requestForm.toDate,
      reason: requestForm.reason.trim() ? requestForm.reason.trim() : null,
    }
  }

  async function runPreview() {
    const body = buildRequest()
    if (!body) {
      return
    }
    setPreviewing(true)
    setRequestError(null)
    try {
      setPreview(await api.previewLeave(body))
    } catch (cause) {
      setPreview(null)
      setRequestError(errorMessage(cause))
    } finally {
      setPreviewing(false)
    }
  }

  async function submitRequest(event: FormEvent) {
    event.preventDefault()
    const body = buildRequest()
    if (!body) {
      return
    }
    setSubmitting(true)
    setRequestError(null)
    try {
      await api.createLeave(body)
      setRequestOpen(false)
      setPreview(null)
      setNotice({
        kind: 'ok',
        text: 'Leave request submitted. It stays pending until a manager decides.',
      })
      await load()
    } catch (cause) {
      setRequestError(errorMessage(cause))
    } finally {
      setSubmitting(false)
    }
  }

  const todayValue = today()
  const availableCredits = credits.filter(
    (credit) =>
      credit.status === 'EARNED' && (!credit.expiresOn || credit.expiresOn >= todayValue),
  ).length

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
          <button type="button" className="btn primary" onClick={openRequest}>
            Request leave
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

      <details className="panel" open>
        <summary>
          Comp-off credits
          <span className="muted">· {availableCredits} available</span>
        </summary>
        {canManage && (
          <div className="panel-toolbar">
            <button type="button" className="btn small primary" onClick={() => setGrantOpen(true)}>
              Grant credit
            </button>
          </div>
        )}
        {creditsError ? (
          <p className="grid-hint">{creditsError}</p>
        ) : credits.length === 0 ? (
          <p className="grid-hint">
            No comp-off credits yet. A credit lets a manager turn one of the employee&apos;s
            working days into a day off from the roster grid.
          </p>
        ) : (
          <div className="table-scroll">
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">Employee</th>
                  <th scope="col">Earned on</th>
                  <th scope="col">Status</th>
                  <th scope="col">Expires</th>
                  <th scope="col">Availed on</th>
                  <th scope="col">Note</th>
                </tr>
              </thead>
              <tbody>
                {credits.map((credit) => (
                  <tr key={credit.id}>
                    <td>{credit.employeeName ?? `Employee ${credit.employeeId}`}</td>
                    <td>{formatDay(credit.earnedOn)}</td>
                    <td>
                      <span className="chip">{titleCase(credit.status)}</span>
                    </td>
                    <td className="muted">
                      {credit.expiresOn ? formatDay(credit.expiresOn) : 'No expiry'}
                    </td>
                    <td className="muted">
                      {credit.availedOn ? formatDay(credit.availedOn) : '—'}
                    </td>
                    <td className="muted">{credit.note ?? '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </details>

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
              Approving leave removes this person from the engine&apos;s capacity for those
              days. If a roster already exists, you will be told to regenerate it.
            </p>
          )}
        </Modal>
      )}

      {requestOpen && (
        <Modal
          title="Request leave"
          subtitle={
            canManage
              ? 'For an employee in your scope. It stays pending until a manager decides.'
              : 'For yourself. It stays pending until a manager decides.'
          }
          onClose={() => setRequestOpen(false)}
          footer={
            <>
              <button
                type="button"
                className="btn ghost"
                onClick={() => setRequestOpen(false)}
                disabled={submitting}
              >
                Cancel
              </button>
              <button
                type="button"
                className="btn ghost"
                onClick={() => void runPreview()}
                disabled={previewing || submitting}
              >
                {previewing ? 'Checking…' : 'Preview impact'}
              </button>
              <button
                type="submit"
                form="leave-request-form"
                className="btn primary"
                disabled={submitting}
              >
                {submitting ? 'Submitting…' : 'Submit request'}
              </button>
            </>
          }
        >
          <form id="leave-request-form" className="form" onSubmit={(event) => void submitRequest(event)}>
            {requestError && <div className="form-error">{requestError}</div>}

            {canManage && (
              <label className="field">
                <span>Employee *</span>
                <select
                  value={requestForm.employeeId}
                  onChange={(event) => {
                    setRequestForm((previous) => ({
                      ...previous,
                      employeeId: event.target.value,
                    }))
                    setPreview(null)
                  }}
                >
                  <option value="">Select an employee</option>
                  {employees.map((employee) => (
                    <option key={employee.id} value={employee.id}>
                      {employee.fullName} · {employee.code}
                    </option>
                  ))}
                </select>
              </label>
            )}

            <label className="field">
              <span>Leave type *</span>
              <select
                value={requestForm.leaveType}
                onChange={(event) => {
                  setRequestForm((previous) => ({ ...previous, leaveType: event.target.value }))
                  setPreview(null)
                }}
              >
                {LEAVE_TYPES.map((type) => (
                  <option key={type} value={type}>
                    {titleCase(type)}
                  </option>
                ))}
              </select>
            </label>

            <label className="field">
              <span>From *</span>
              <input
                type="date"
                value={requestForm.fromDate}
                onChange={(event) => {
                  setRequestForm((previous) => ({ ...previous, fromDate: event.target.value }))
                  setPreview(null)
                }}
              />
            </label>

            <label className="field">
              <span>To *</span>
              <input
                type="date"
                value={requestForm.toDate}
                onChange={(event) => {
                  setRequestForm((previous) => ({ ...previous, toDate: event.target.value }))
                  setPreview(null)
                }}
              />
            </label>

            <label className="field">
              <span>Reason (optional)</span>
              <textarea
                rows={3}
                maxLength={255}
                value={requestForm.reason}
                onChange={(event) =>
                  setRequestForm((previous) => ({ ...previous, reason: event.target.value }))
                }
                placeholder="Why do you need this leave?"
              />
            </label>

            {preview && (
              <div className="dialog-section">
                <h3>Impact preview</h3>
                <div className="preview-grid">
                  <div>
                    <span>Calendar days</span>
                    <strong>{preview.calendarDays}</strong>
                  </div>
                  <div>
                    <span>Weekdays</span>
                    <strong>{preview.weekdays}</strong>
                  </div>
                  <div>
                    <span>Rostered working days</span>
                    <strong>{preview.scheduledWorkingDays}</strong>
                  </div>
                  <div>
                    <span>Coverage at risk</span>
                    <strong>{preview.coverageAtRisk}</strong>
                  </div>
                </div>
                {preview.months.length > 0 && (
                  <p>
                    Months touched: <strong>{preview.months.join(', ')}</strong>
                  </p>
                )}
                {preview.affectedBrandProcesses.length > 0 && (
                  <p>
                    Brand-processes affected:{' '}
                    <strong>{preview.affectedBrandProcesses.join(', ')}</strong>
                  </p>
                )}
                {!preview.rosterExists && <p>No roster exists for these dates yet.</p>}
                {preview.publishedOverlap && (
                  <p className="form-error">
                    This overlaps a published roster. Approving it will require a new version.
                  </p>
                )}
                {preview.warnings.length > 0 && (
                  <ul className="warning-list">
                    {preview.warnings.map((warning) => (
                      <li key={warning}>{warning}</li>
                    ))}
                  </ul>
                )}
              </div>
            )}
          </form>
        </Modal>
      )}

      {grantOpen && (
        <EntityDialog
          title="Grant comp-off credit"
          subtitle="A credit can be spent later on one of the employee's working days."
          fields={[
            {
              key: 'employeeId',
              label: 'Employee',
              type: 'select',
              required: true,
              options: employees.map((employee) => ({
                value: employee.id,
                label: `${employee.fullName} · ${employee.code}`,
              })),
            },
            { key: 'earnedOn', label: 'Earned on', type: 'date', required: true },
            {
              key: 'expiresOn',
              label: 'Expires on',
              type: 'date',
              hint: 'Defaults to 90 days after the earned-on date.',
            },
            { key: 'note', label: 'Note', type: 'text' },
          ]}
          initial={{ earnedOn: todayValue }}
          submitLabel="Grant credit"
          onSubmit={async (values) => {
            await api.grantCompOffCredit({
              employeeId: Number(values.employeeId),
              earnedOn: String(values.earnedOn),
              expiresOn: values.expiresOn ? String(values.expiresOn) : null,
              note: values.note ? String(values.note) : null,
            })
            setGrantOpen(false)
            setNotice({ kind: 'ok', text: 'Comp-off credit granted.' })
            await load()
          }}
          onClose={() => setGrantOpen(false)}
        />
      )}
    </div>
  )
}
