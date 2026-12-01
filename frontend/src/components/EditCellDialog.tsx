import { useEffect, useMemo, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, api, errorMessage } from '../api/client'
import type {
  BrandProcessRow,
  CellEditResult,
  DayStatus,
  EmployeeRow,
  MasterData,
  RosterView,
} from '../api/types'
import { Modal } from './Modal'

interface EditCellDialogProps {
  month: string
  view: RosterView
  masterData: MasterData | null
  employee: EmployeeRow
  day: string
  onClose: () => void
  onSaved: (result: CellEditResult) => void
  onStale: () => void
}

/**
 * Only two statuses are set by hand. Leave comes from an approved leave request and
 * unavailability from an availability block; allowing a manager to type them here would
 * bypass that approval trail. The server enforces the same list.
 */
const STATUSES: Array<{ value: DayStatus; label: string }> = [
  { value: 'WORKING', label: 'Working' },
  { value: 'WEEKLY_OFF', label: 'Weekly off' },
]

const MANUAL_STATUSES = new Set<DayStatus>(['WORKING', 'WEEKLY_OFF'])

function activeAssignments(
  masterData: MasterData | null,
  view: RosterView,
  employeeId: number,
  day: string,
): BrandProcessRow[] {
  if (!masterData) {
    return []
  }
  const visible = new Set(view.brandProcesses.map((brandProcess) => brandProcess.id))
  const ids = new Set<number>()
  for (const assignment of masterData.assignments) {
    if (assignment.employeeId !== employeeId) {
      continue
    }
    if (assignment.effectiveFrom > day) {
      continue
    }
    if (assignment.effectiveTo && assignment.effectiveTo < day) {
      continue
    }
    if (visible.has(assignment.brandProcessId)) {
      ids.add(assignment.brandProcessId)
    }
  }
  return view.brandProcesses
    .filter((brandProcess) => ids.has(brandProcess.id))
    .sort((a, b) => (a.brandName ?? '').localeCompare(b.brandName ?? ''))
}

export function EditCellDialog({
  month,
  view,
  masterData,
  employee,
  day,
  onClose,
  onSaved,
  onStale,
}: EditCellDialogProps) {
  const current = view.cells.find((cell) => cell.employeeId === employee.id && cell.day === day)
  const options = useMemo(
    () => activeAssignments(masterData, view, employee.id, day),
    [masterData, view, employee.id, day],
  )

  const [status, setStatus] = useState<DayStatus>(
    current && MANUAL_STATUSES.has(current.status) ? current.status : 'WEEKLY_OFF',
  )
  const [brandProcessId, setBrandProcessId] = useState<number | null>(
    current?.brandProcessId ?? null,
  )
  const [note, setNote] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (status === 'WORKING' && brandProcessId == null && options.length > 0) {
      setBrandProcessId(options[0].id)
    }
  }, [status, brandProcessId, options])

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (status === 'WORKING' && brandProcessId == null) {
      setError('Choose a brand-process for a working day.')
      return
    }
    setSaving(true)
    setError(null)
    try {
      const result = await api.editCell(month, view.version, {
        employeeId: employee.id,
        day,
        status,
        brandProcessId: status === 'WORKING' ? brandProcessId : null,
        rowVersion: view.rowVersion,
        note: note.trim() ? note.trim() : null,
      })
      onSaved(result)
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 409) {
        onStale()
        return
      }
      setError(errorMessage(cause))
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal
      title={`Edit ${employee.fullName}`}
      subtitle={`${day} · version ${view.version}`}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn ghost" onClick={onClose} disabled={saving}>
            Cancel
          </button>
          <button type="submit" form="edit-cell-form" className="btn primary" disabled={saving}>
            {saving ? 'Saving…' : 'Save change'}
          </button>
        </>
      }
    >
      <form id="edit-cell-form" className="form" onSubmit={submit}>
        {error && <div className="form-error">{error}</div>}

        <label className="field">
          <span>Status</span>
          <select
            value={status}
            onChange={(event) => setStatus(event.target.value as DayStatus)}
          >
            {STATUSES.map((entry) => (
              <option key={entry.value} value={entry.value}>
                {entry.label}
              </option>
            ))}
          </select>
        </label>

        {current && !MANUAL_STATUSES.has(current.status) && (
          <p className="form-hint">
            This day is currently {current.status === 'LEAVE' ? 'approved leave' : 'unavailable'}.
            Leave and availability are managed from their own workflows, so this dialog can
            only mark the day as working or a weekly off.
          </p>
        )}

        {status === 'WORKING' && (
          <label className="field">
            <span>Brand-process</span>
            <select
              value={brandProcessId ?? ''}
              onChange={(event) =>
                setBrandProcessId(event.target.value ? Number(event.target.value) : null)
              }
            >
              <option value="">Select a brand-process</option>
              {options.map((brandProcess) => (
                <option key={brandProcess.id} value={brandProcess.id}>
                  {brandProcess.brandName} / {brandProcess.processName}
                </option>
              ))}
            </select>
            {options.length === 0 && (
              <small className="field-hint">
                This employee has no active assignment on {day}, so they cannot be made to work.
              </small>
            )}
          </label>
        )}

        <label className="field">
          <span>Note (optional)</span>
          <input
            type="text"
            maxLength={255}
            value={note}
            onChange={(event) => setNote(event.target.value)}
            placeholder="Why is this cell changing?"
          />
        </label>

        <p className="form-hint">
          The server re-checks leave, assignments, process calendars and your scope. Coverage gaps
          are allowed but reported.
        </p>
      </form>
    </Modal>
  )
}
