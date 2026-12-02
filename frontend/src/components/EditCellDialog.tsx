import { useEffect, useMemo, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, api, errorMessage } from '../api/client'
import type {
  BrandProcessRow,
  CellEditResult,
  CompOffSummary,
  DayStatus,
  EmployeeRow,
  MasterData,
  OffSwapPreview,
  OffSwapResult,
  RosterView,
} from '../api/types'
import { formatDay } from '../lib/format'
import { Modal } from './Modal'

interface EditCellDialogProps {
  month: string
  view: RosterView
  masterData: MasterData | null
  employee: EmployeeRow
  day: string
  onClose: () => void
  onSaved: (result: CellEditResult) => void
  onOffSwap: (result: OffSwapResult) => void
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
  onOffSwap,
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

  const [swapDay, setSwapDay] = useState('')
  const [swapPreview, setSwapPreview] = useState<OffSwapPreview | null>(null)
  const [swapError, setSwapError] = useState<string | null>(null)
  const [swapping, setSwapping] = useState(false)

  const [compOff, setCompOff] = useState<CompOffSummary | null>(null)
  const [compOffError, setCompOffError] = useState<string | null>(null)
  const [takingCompOff, setTakingCompOff] = useState(false)

  useEffect(() => {
    if (status === 'WORKING' && brandProcessId == null && options.length > 0) {
      setBrandProcessId(options[0].id)
    }
  }, [status, brandProcessId, options])

  useEffect(() => {
    let cancelled = false
    api
      .compOffSummary(employee.id)
      .then((summary) => {
        if (!cancelled) {
          setCompOff(summary)
        }
      })
      .catch(() => {
        if (!cancelled) {
          setCompOff(null)
        }
      })
    return () => {
      cancelled = true
    }
  }, [employee.id])

  const workingDays = useMemo(() => {
    if (current?.status !== 'WEEKLY_OFF') {
      return []
    }
    return view.cells
      .filter(
        (cell) =>
          cell.employeeId === employee.id && cell.status === 'WORKING' && cell.day !== day,
      )
      .sort((a, b) => a.day.localeCompare(b.day))
  }, [view, employee.id, day, current?.status])

  function brandProcessLabel(brandProcessId?: number): string {
    if (brandProcessId == null) {
      return 'Working'
    }
    const brandProcess = view.brandProcesses.find((entry) => entry.id === brandProcessId)
    return brandProcess
      ? `${brandProcess.brandName ?? 'Brand'} / ${brandProcess.processName ?? 'Process'}`
      : `Brand-process ${brandProcessId}`
  }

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

  async function previewSwap() {
    if (!swapDay) {
      return
    }
    setSwapping(true)
    setSwapError(null)
    setSwapPreview(null)
    try {
      const result = await api.offSwapPreview(month, view.version, {
        employeeId: employee.id,
        fromDay: day,
        toDay: swapDay,
        rowVersion: view.rowVersion,
      })
      setSwapPreview(result)
      if (!result.feasible) {
        setSwapError(result.reason ?? 'This swap is not allowed.')
      }
    } catch (cause) {
      setSwapError(errorMessage(cause))
    } finally {
      setSwapping(false)
    }
  }

  async function applySwap() {
    if (!swapDay || !swapPreview?.feasible) {
      return
    }
    setSwapping(true)
    setSwapError(null)
    try {
      const result = await api.offSwap(month, view.version, {
        employeeId: employee.id,
        fromDay: day,
        toDay: swapDay,
        rowVersion: view.rowVersion,
        note: note.trim() ? note.trim() : null,
      })
      onOffSwap(result)
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 409) {
        onStale()
        return
      }
      setSwapError(errorMessage(cause))
    } finally {
      setSwapping(false)
    }
  }

  async function takeCompOff() {
    setTakingCompOff(true)
    setCompOffError(null)
    try {
      const result = await api.takeCompOff(month, view.version, {
        employeeId: employee.id,
        day,
        rowVersion: view.rowVersion,
        note: note.trim() ? note.trim() : null,
      })
      onSaved(result)
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 409) {
        onStale()
        return
      }
      setCompOffError(errorMessage(cause))
    } finally {
      setTakingCompOff(false)
    }
  }

  const busy = saving || swapping || takingCompOff

  return (
    <Modal
      title={`Edit ${employee.fullName}`}
      subtitle={`${formatDay(day)} · version ${view.version}`}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn ghost" onClick={onClose} disabled={busy}>
            Cancel
          </button>
          <button type="submit" form="edit-cell-form" className="btn primary" disabled={busy}>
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
            This day is currently{' '}
            {current.status === 'LEAVE'
              ? 'approved leave'
              : current.status === 'COMP_OFF'
                ? 'a comp-off'
                : 'unavailable'}
            . Leave and availability are managed from their own workflows, so this dialog can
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
                This employee has no active assignment on {formatDay(day)}, so they cannot be
                made to work.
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

        {current?.status === 'WEEKLY_OFF' && (
          <div className="dialog-section">
            <h3>Move this weekly off</h3>
            <p>
              Swap this rest day with one of {employee.fullName}&apos;s working days. The brand
              worked on that day moves here, so the number of working days and the brand both
              stay the same.
            </p>
            <label className="field">
              <span>Swap with</span>
              <select
                value={swapDay}
                onChange={(event) => {
                  setSwapDay(event.target.value)
                  setSwapPreview(null)
                  setSwapError(null)
                }}
              >
                <option value="">Select a working day</option>
                {workingDays.map((cell) => (
                  <option key={cell.day} value={cell.day}>
                    {formatDay(cell.day)} · {brandProcessLabel(cell.brandProcessId)}
                  </option>
                ))}
              </select>
              {workingDays.length === 0 && (
                <small className="field-hint">
                  There are no other working days in this month to swap with.
                </small>
              )}
            </label>
            <div className="row-actions">
              <button
                type="button"
                className="btn small"
                onClick={() => void previewSwap()}
                disabled={!swapDay || swapping}
              >
                Preview
              </button>
              <button
                type="button"
                className="btn small primary"
                onClick={() => void applySwap()}
                disabled={!swapPreview?.feasible || swapping}
              >
                {swapping ? 'Working…' : 'Swap days'}
              </button>
            </div>
            {swapError && <div className="form-error">{swapError}</div>}
            {swapPreview?.feasible && (
              <p className="form-hint">
                {formatDay(day)} becomes working for{' '}
                {swapPreview.brandProcessLabel ?? 'the same brand'} and {formatDay(swapDay)}{' '}
                becomes the weekly off.
              </p>
            )}
            {swapPreview && swapPreview.warnings.length > 0 && (
              <ul className="warning-list">
                {swapPreview.warnings.map((warning) => (
                  <li key={warning}>{warning}</li>
                ))}
              </ul>
            )}
          </div>
        )}

        {current?.status === 'WORKING' && compOff && (
          <div className="dialog-section">
            <h3>Comp-off</h3>
            {compOff.available > 0 ? (
              <>
                <p>
                  {compOff.available} unexpired credit
                  {compOff.available === 1 ? '' : 's'} available. Taking one turns this working
                  day into a day off and consumes the oldest credit.
                </p>
                <div className="row-actions">
                  <button
                    type="button"
                    className="btn small"
                    onClick={() => void takeCompOff()}
                    disabled={busy}
                  >
                    {takingCompOff ? 'Applying…' : 'Take comp-off'}
                  </button>
                </div>
              </>
            ) : (
              <p>
                No unexpired comp-off credits. An administrator can grant one from the Leave
                page.
              </p>
            )}
            {compOffError && <div className="form-error">{compOffError}</div>}
          </div>
        )}

        <p className="form-hint">
          The server re-checks leave, assignments, process calendars and your scope. Coverage
          gaps are allowed but reported.
        </p>
      </form>
    </Modal>
  )
}
