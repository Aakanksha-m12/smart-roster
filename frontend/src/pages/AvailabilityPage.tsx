import { useCallback, useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { api, errorMessage } from '../api/client'
import type {
  AvailabilityPreview,
  AvailabilityRequest,
  AvailabilityRow,
  EmployeeRow,
} from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { Banner, EmptyState } from '../components/Feedback'
import { Modal } from '../components/Modal'
import { formatDay, formatRange, titleCase } from '../lib/format'

interface AvailabilityPageProps {
  month: string
  reloadToken: number
}

interface BlockForm {
  employeeId: string
  fromDate: string
  toDate: string
  kind: string
  note: string
}

const KINDS = ['TRAINING', 'MEETING', 'PERSONAL', 'OTHER']

function monthEnd(month: string): string {
  const [year, index] = month.split('-').map(Number)
  if (!year || !index) {
    return `${month}-28`
  }
  const last = new Date(year, index, 0).getDate()
  return `${month}-${String(last).padStart(2, '0')}`
}

function emptyForm(month: string): BlockForm {
  return {
    employeeId: '',
    fromDate: `${month}-01`,
    toDate: monthEnd(month),
    kind: 'TRAINING',
    note: '',
  }
}

export function AvailabilityPage({ month, reloadToken }: AvailabilityPageProps) {
  const { me } = useAuth()
  const canManage = me?.role === 'ADMIN' || me?.role === 'POD_LEAD'

  const [blocks, setBlocks] = useState<AvailabilityRow[]>([])
  const [employees, setEmployees] = useState<EmployeeRow[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<{ kind: 'ok' | 'warn' | 'error'; text: string } | null>(
    null,
  )

  const [formOpen, setFormOpen] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [form, setForm] = useState<BlockForm>(() => emptyForm(month))
  const [preview, setPreview] = useState<AvailabilityPreview | null>(null)
  const [previewing, setPreviewing] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [deleting, setDeleting] = useState<number | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      setBlocks(await api.availability(month))
    } catch (cause) {
      setError(errorMessage(cause))
    } finally {
      setLoading(false)
    }
  }, [month])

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

  function openCreate() {
    setEditingId(null)
    setForm(emptyForm(month))
    setPreview(null)
    setFormError(null)
    setFormOpen(true)
  }

  function openEdit(block: AvailabilityRow) {
    setEditingId(block.id)
    setForm({
      employeeId: String(block.employeeId),
      fromDate: block.fromDate,
      toDate: block.toDate,
      kind: block.kind,
      note: block.note ?? '',
    })
    setPreview(null)
    setFormError(null)
    setFormOpen(true)
  }

  function buildRequest(): AvailabilityRequest | null {
    if (!form.fromDate || !form.toDate) {
      setFormError('Choose both a start and an end date.')
      return null
    }
    if (form.toDate < form.fromDate) {
      setFormError('The end date cannot be before the start date.')
      return null
    }
    if (canManage && !editingId && !form.employeeId) {
      setFormError('Choose an employee.')
      return null
    }
    return {
      employeeId: canManage && form.employeeId ? Number(form.employeeId) : null,
      fromDate: form.fromDate,
      toDate: form.toDate,
      kind: form.kind,
      note: form.note.trim() ? form.note.trim() : null,
    }
  }

  async function runPreview() {
    const body = buildRequest()
    if (!body) {
      return
    }
    setPreviewing(true)
    setFormError(null)
    try {
      setPreview(await api.previewAvailability(body))
    } catch (cause) {
      setPreview(null)
      setFormError(errorMessage(cause))
    } finally {
      setPreviewing(false)
    }
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    const body = buildRequest()
    if (!body) {
      return
    }
    setSubmitting(true)
    setFormError(null)
    try {
      const result =
        editingId == null
          ? await api.createAvailability(body)
          : await api.updateAvailability(editingId, body)
      setFormOpen(false)
      setPreview(null)
      setNotice(
        result.regenerationRecommended
          ? {
              kind: 'warn',
              text: 'Saved. A roster overlaps these dates: repair or regenerate the affected month so the block is respected.',
            }
          : { kind: 'ok', text: 'Availability saved.' },
      )
      await load()
    } catch (cause) {
      setFormError(errorMessage(cause))
    } finally {
      setSubmitting(false)
    }
  }

  async function remove(block: AvailabilityRow) {
    if (
      !window.confirm(
        `Remove the ${block.kind.toLowerCase()} block for ${block.employeeName ?? 'this employee'}?`,
      )
    ) {
      return
    }
    setDeleting(block.id)
    try {
      await api.deleteAvailability(block.id)
      setNotice({ kind: 'ok', text: 'Availability block removed.' })
      await load()
    } catch (cause) {
      setNotice({ kind: 'error', text: errorMessage(cause) })
    } finally {
      setDeleting(null)
    }
  }

  if (loading) {
    return <div className="page-loading">Loading availability…</div>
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
          <h1>Availability · {month}</h1>
          <div className="meta-row">
            <span>{blocks.length} block(s) overlap this month</span>
            <span>Training, meetings and personal time remove capacity without a leave balance.</span>
          </div>
        </div>
        <div className="page-actions">
          <button type="button" className="btn ghost" onClick={() => void load()}>
            Refresh
          </button>
          <button type="button" className="btn primary" onClick={openCreate}>
            Add block
          </button>
        </div>
      </div>

      {notice && (
        <Banner kind={notice.kind} onDismiss={() => setNotice(null)}>
          {notice.text}
        </Banner>
      )}

      {blocks.length === 0 ? (
        <EmptyState title="No availability blocks in this month">
          Blocks are planned unavailability such as training or a meeting. They are not leave
          requests and do not need approval, but the scheduler treats them as unavailable days.
        </EmptyState>
      ) : (
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Employee</th>
                <th scope="col">Pod</th>
                <th scope="col">Kind</th>
                <th scope="col">Dates</th>
                <th scope="col">Days</th>
                <th scope="col">Note</th>
                <th scope="col">Actions</th>
              </tr>
            </thead>
            <tbody>
              {blocks.map((block) => (
                <tr key={block.id}>
                  <td>{block.employeeName ?? `Employee ${block.employeeId}`}</td>
                  <td>{block.podName ?? '—'}</td>
                  <td>{titleCase(block.kind)}</td>
                  <td>{formatRange(block.fromDate, block.toDate)}</td>
                  <td>{block.days}</td>
                  <td className="muted">{block.note ?? '—'}</td>
                  <td>
                    <div className="row-actions">
                      <button type="button" className="btn small" onClick={() => openEdit(block)}>
                        Edit
                      </button>
                      <button
                        type="button"
                        className="btn small danger"
                        disabled={deleting === block.id}
                        onClick={() => void remove(block)}
                      >
                        {deleting === block.id ? 'Removing…' : 'Remove'}
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {formOpen && (
        <Modal
          title={editingId == null ? 'Add availability block' : 'Edit availability block'}
          subtitle={
            canManage
              ? 'For an employee in your scope. The engine treats these days as unavailable.'
              : 'For yourself. The engine treats these days as unavailable.'
          }
          onClose={() => setFormOpen(false)}
          footer={
            <>
              <button
                type="button"
                className="btn ghost"
                onClick={() => setFormOpen(false)}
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
                form="availability-form"
                className="btn primary"
                disabled={submitting}
              >
                {submitting ? 'Saving…' : 'Save block'}
              </button>
            </>
          }
        >
          <form
            id="availability-form"
            className="form"
            onSubmit={(event) => void submit(event)}
          >
            {formError && <div className="form-error">{formError}</div>}

            {canManage && (
              <label className="field">
                <span>Employee *</span>
                <select
                  value={form.employeeId}
                  disabled={editingId != null}
                  onChange={(event) => {
                    setForm((previous) => ({ ...previous, employeeId: event.target.value }))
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
              <span>Kind *</span>
              <select
                value={form.kind}
                onChange={(event) => {
                  setForm((previous) => ({ ...previous, kind: event.target.value }))
                  setPreview(null)
                }}
              >
                {KINDS.map((kind) => (
                  <option key={kind} value={kind}>
                    {titleCase(kind)}
                  </option>
                ))}
              </select>
            </label>

            <label className="field">
              <span>From *</span>
              <input
                type="date"
                value={form.fromDate}
                onChange={(event) => {
                  setForm((previous) => ({ ...previous, fromDate: event.target.value }))
                  setPreview(null)
                }}
              />
            </label>

            <label className="field">
              <span>To *</span>
              <input
                type="date"
                value={form.toDate}
                onChange={(event) => {
                  setForm((previous) => ({ ...previous, toDate: event.target.value }))
                  setPreview(null)
                }}
              />
            </label>

            <label className="field">
              <span>Note (optional)</span>
              <textarea
                rows={3}
                maxLength={255}
                value={form.note}
                onChange={(event) =>
                  setForm((previous) => ({ ...previous, note: event.target.value }))
                }
                placeholder="Context for the employee and the audit trail"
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
                    This overlaps a published roster. Repair the affected month after saving.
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

      <p className="grid-hint">
        Today is {formatDay(new Date().toISOString().slice(0, 10))}. Blocks are scoped to the
        employee or pod you can see.
      </p>
    </div>
  )
}
