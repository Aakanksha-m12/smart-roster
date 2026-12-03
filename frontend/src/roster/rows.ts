import type {
  BrandProcessRow,
  CellRow,
  CoverageReport,
  EmployeeRow,
  RosterView,
} from '../api/types'
import type { CoverageDay, GridCell, GridGroup, GridRow } from '../components/RosterGrid'

export type ViewMode = 'company' | 'pod' | 'brand' | 'process' | 'employee'

export interface BuiltRows {
  groups: GridGroup[]
  rows: GridRow[]
  rowHeader: string
}

function indexCells(cells: CellRow[]): Map<string, CellRow> {
  const index = new Map<string, CellRow>()
  for (const cell of cells) {
    index.set(`${cell.employeeId}|${cell.day}`, cell)
  }
  return index
}

function indexBrandProcesses(view: RosterView): Map<number, BrandProcessRow> {
  const index = new Map<number, BrandProcessRow>()
  for (const brandProcess of view.brandProcesses) {
    index.set(brandProcess.id, brandProcess)
  }
  return index
}

function employeeCell(
  cell: CellRow | undefined,
  brandProcesses: Map<number, BrandProcessRow>,
  clickable: boolean,
  showBrandCode: boolean,
): GridCell {
  if (!cell) {
    return { text: '·', tone: 'empty', clickable }
  }
  const locked = cell.locked === true
  switch (cell.status) {
    case 'WORKING': {
      const brandProcess = cell.brandProcessId
        ? brandProcesses.get(cell.brandProcessId)
        : undefined
      const label = brandProcess
        ? `${brandProcess.brandName ?? 'Brand'} / ${brandProcess.processName ?? 'Process'}`
        : 'Working'
      const processCode = brandProcess?.processCode ?? 'W'
      /*
       * Relief and multi-brand people need the client in the cell: the same process code
       * can belong to several brands, and "CS" alone does not say whose CS it is.
       * Single-brand, non-relief cells stay compact.
       */
      const code =
        (cell.relief || showBrandCode) && brandProcess?.brandCode
          ? `${brandProcess.brandCode}·${processCode}`
          : processCode
      return {
        text: cell.relief ? `${code}*` : code,
        tone: cell.relief ? 'relief' : 'working',
        title: cell.relief
          ? `${label} (relief - not their assigned process)`
          : label,
        clickable,
        locked,
      }
    }
    case 'LEAVE':
      return { text: 'LV', tone: 'leave', title: 'Approved leave', clickable, locked }
    case 'PUBLIC_HOLIDAY':
      return { text: 'PH', tone: 'holiday', title: 'Public holiday', clickable, locked }
    case 'COMP_OFF':
      return {
        text: 'CO',
        tone: 'comp',
        title: 'Comp-off (availed from earned credit)',
        clickable,
        locked,
      }
    case 'UNAVAILABLE':
      return {
        text: 'BLK',
        tone: 'unavailable',
        title: cell.note ? `Unavailable: ${cell.note}` : 'Unavailable',
        clickable,
        locked,
      }
    case 'CLOSED':
    case 'NOT_SCHEDULED':
      return {
        text: '·',
        tone: 'closed',
        title: 'Client calendar closed (counts towards weekly rest)',
        clickable,
        locked,
      }
    case 'IDLE_AVAILABLE':
      return {
        text: 'IDL',
        tone: 'idle',
        title: 'Available but not scheduled - capacity was left unused',
        clickable,
        locked,
      }
    case 'WEEKLY_OFF':
      return { text: 'OFF', tone: 'off', title: 'Weekly off', clickable, locked }
    default:
      return { text: '·', tone: 'empty', title: 'No data for this day', clickable, locked }
  }
}

function compareEmployees(a: EmployeeRow, b: EmployeeRow): number {
  if (a.podId !== b.podId) {
    return a.podId - b.podId
  }
  return a.fullName.localeCompare(b.fullName)
}

/**
 * People-oriented views: Company, Pod and Employee.
 *
 * Every row is one employee, so a cell can be edited in place. Only the grouping
 * changes between the three views.
 */
export function buildEmployeeRows(options: {
  view: RosterView
  mode: 'company' | 'pod' | 'employee'
  employeeId?: number | null
  canEdit: (employee: EmployeeRow) => boolean
}): BuiltRows {
  const { view, mode, employeeId, canEdit } = options
  const cells = indexCells(view.cells)
  const brandProcesses = indexBrandProcesses(view)

  let employees = [...view.employees].sort(compareEmployees)
  if (mode === 'employee') {
    employees = employees.filter((employee) => employee.id === employeeId)
  }

  const groupFor = (employee: EmployeeRow): string =>
    mode === 'pod' ? `pod-${employee.podId}` : mode === 'employee' ? 'selected' : 'all'

  const groups: GridGroup[] = []
  if (mode === 'pod') {
    const seen = new Set<number>()
    for (const employee of employees) {
      if (seen.has(employee.podId)) {
        continue
      }
      seen.add(employee.podId)
      groups.push({
        key: `pod-${employee.podId}`,
        label: employee.podName ?? `Pod ${employee.podId}`,
      })
    }
  } else {
    groups.push({
      key: mode === 'employee' ? 'selected' : 'all',
      label: mode === 'employee' ? 'Selected employee' : 'All employees',
    })
  }

  const rows: GridRow[] = employees.map((employee) => {
    const clickable = canEdit(employee)
    const brandCount = (employee.brands ?? '')
      .split(',')
      .map((brand) => brand.trim())
      .filter(Boolean).length
    const showBrandCode = brandCount > 1
    return {
      key: `employee-${employee.id}`,
      label: employee.fullName,
      sublabel: [
        employee.code,
        employee.roleTitle,
        employee.podName,
        employee.brands,
      ]
        .filter(Boolean)
        .join(' · '),
      group: groupFor(employee),
      cells: view.days.map((day) =>
        employeeCell(
          cells.get(`${employee.id}|${day}`),
          brandProcesses,
          clickable,
          showBrandCode,
        ),
      ),
    }
  })

  return { groups, rows, rowHeader: 'Employee' }
}

/**
 * Coverage-oriented views: Brand and Process.
 *
 * Rows are brand-processes and each cell is covered/required for that day, which is
 * the question a manager asks of a brand view. These cells are read-only; edits happen
 * on the employee rows where the person is unambiguous.
 */
export function buildProcessRows(options: {
  view: RosterView
  coverage: CoverageReport | null
  mode: 'brand' | 'process'
}): BuiltRows {
  const { view, coverage, mode } = options
  const byBrandProcessDay = new Map<string, { required: number; covered: number }>()
  for (const row of coverage?.rows ?? []) {
    byBrandProcessDay.set(`${row.brandProcessId}|${row.day}`, {
      required: row.required,
      covered: row.covered,
    })
  }

  const groupFor = (brandProcess: BrandProcessRow): string =>
    mode === 'brand' ? `brand-${brandProcess.brandId}` : `process-${brandProcess.processId}`
  const groupLabel = (brandProcess: BrandProcessRow): string =>
    mode === 'brand'
      ? brandProcess.brandName ?? `Brand ${brandProcess.brandId}`
      : brandProcess.processName ?? `Process ${brandProcess.processId}`

  const sorted = [...view.brandProcesses].sort((a, b) => {
    const byGroup = groupLabel(a).localeCompare(groupLabel(b))
    return byGroup !== 0
      ? byGroup
      : (a.processCode ?? '').localeCompare(b.processCode ?? '')
  })

  const groups: GridGroup[] = []
  const seen = new Set<string>()
  for (const brandProcess of sorted) {
    const key = groupFor(brandProcess)
    if (seen.has(key)) {
      continue
    }
    seen.add(key)
    groups.push({ key, label: groupLabel(brandProcess) })
  }

  const rows: GridRow[] = sorted.map((brandProcess) => ({
    key: `brand-process-${brandProcess.id}`,
    label:
      mode === 'brand'
        ? brandProcess.processName ?? `Process ${brandProcess.processId}`
        : `${brandProcess.brandName ?? 'Brand'} · ${brandProcess.processName ?? 'Process'}`,
    sublabel: `min ${brandProcess.minHeadcount ?? 0} · ${brandProcess.calendarCode ?? 'calendar'}`,
    group: groupFor(brandProcess),
    cells: view.days.map((day) => {
      const entry = byBrandProcessDay.get(`${brandProcess.id}|${day}`)
      if (!entry) {
        return { text: '·', tone: 'closed', title: 'No coverage row for this day' }
      }
      if (entry.required === 0) {
        return { text: '–', tone: 'closed', title: 'Closed on this day' }
      }
      const deficit = Math.max(0, entry.required - entry.covered)
      return {
        text: `${entry.covered}/${entry.required}`,
        tone: deficit > 0 ? 'gap' : 'ok',
        title:
          deficit > 0
            ? `${deficit} short of ${entry.required} required`
            : `${entry.covered} of ${entry.required} covered`,
      }
    }),
  }))

  return { groups, rows, rowHeader: mode === 'brand' ? 'Process' : 'Brand / process' }
}

/** Sums coverage rows into the per-day footer, filling days with no rows with zeroes. */
export function toCoverageDays(
  days: string[],
  coverage: CoverageReport | null,
): CoverageDay[] | null {
  if (!coverage) {
    return null
  }
  const totals = new Map<string, { required: number; covered: number }>()
  for (const row of coverage.rows) {
    const current = totals.get(row.day) ?? { required: 0, covered: 0 }
    current.required += row.required
    current.covered += row.covered
    totals.set(row.day, current)
  }
  return days.map((day) => {
    const entry = totals.get(day) ?? { required: 0, covered: 0 }
    return {
      day,
      required: entry.required,
      covered: entry.covered,
      deficit: Math.max(0, entry.required - entry.covered),
    }
  })
}
