import { Fragment } from 'react'

export type CellTone =
  | 'working'
  | 'relief'
  | 'off'
  | 'holiday'
  | 'leave'
  | 'comp'
  | 'unavailable'
  | 'empty'
  | 'idle'
  | 'gap'
  | 'ok'
  | 'closed'

export interface GridCell {
  text: string
  tone: CellTone
  title?: string
  clickable?: boolean
  /** A manager locked this cell; a repair must not change it. */
  locked?: boolean
}

export interface GridRow {
  key: string
  label: string
  sublabel?: string
  group: string
  cells: GridCell[]
}

export interface GridGroup {
  key: string
  label: string
  note?: string
}

export interface CoverageDay {
  day: string
  required: number
  covered: number
  deficit: number
}

interface RosterGridProps {
  days: string[]
  groups: GridGroup[]
  rows: GridRow[]
  /** Per-day coverage totals. Null means the caller may not see coverage. */
  coverage: CoverageDay[] | null
  coverageNote?: string
  /** Public holidays keyed by ISO day, so the band can name the day it shades. */
  holidays?: Record<string, string>
  rowHeader: string
  emptyMessage?: string
  onCellClick?: (row: GridRow, day: string) => void
}

function dayNumber(day: string): string {
  return String(Number(day.slice(8, 10)))
}

function weekday(day: string): string {
  const year = Number(day.slice(0, 4))
  const month = Number(day.slice(5, 7))
  const date = Number(day.slice(8, 10))
  const index = new Date(Date.UTC(year, month - 1, date)).getUTCDay()
  return ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'][index]
}

function isWeekend(day: string): boolean {
  const label = weekday(day)
  return label === 'Sat' || label === 'Sun'
}

/**
 * The one table every roster view is rendered with.
 *
 * Views differ only in the rows and groups handed to it, so column headers, sticky
 * first column, cell tones and the coverage footer can never drift between views.
 */
export function RosterGrid({
  days,
  groups,
  rows,
  coverage,
  coverageNote,
  holidays,
  rowHeader,
  emptyMessage,
  onCellClick,
}: RosterGridProps) {
  const rowsByGroup = new Map<string, GridRow[]>()
  for (const row of rows) {
    const bucket = rowsByGroup.get(row.group)
    if (bucket) {
      bucket.push(row)
    } else {
      rowsByGroup.set(row.group, [row])
    }
  }

  if (rows.length === 0) {
    return <div className="grid-empty">{emptyMessage ?? 'Nothing to show for this view.'}</div>
  }

  return (
    <div className="grid-scroll">
      <table className="roster-grid">
        <caption className="sr-only">
          Roster grid with one column per day and a coverage footer
        </caption>
        <thead>
          <tr>
            <th className="sticky-col corner" scope="col">
              {rowHeader}
            </th>
            {days.map((day) => (
              <th
                key={day}
                scope="col"
                className={`day-head${isWeekend(day) ? ' weekend' : ''}${
                  holidays?.[day] ? ' holiday' : ''
                }`}
                title={holidays?.[day]}
              >
                <span className="day-num">{dayNumber(day)}</span>
                <span className="day-dow">{weekday(day)}</span>
              </th>
            ))}
          </tr>
          {days.some((day) => holidays?.[day]) && (
            <tr className="holiday-band">
              <th className="sticky-col holiday-band-label" scope="row">
                Holiday
              </th>
              {days.map((day) => (
                <td
                  key={day}
                  className={`holiday-band-cell${holidays?.[day] ? ' has-holiday' : ''}`}
                  title={holidays?.[day]}
                >
                  {holidays?.[day] ?? ''}
                </td>
              ))}
            </tr>
          )}
        </thead>
        <tbody>
          {groups.map((group) => {
            const groupRows = rowsByGroup.get(group.key)
            if (!groupRows || groupRows.length === 0) {
              return null
            }
            return (
              <Fragment key={group.key}>
                <tr className="group-row">
                  <td className="sticky-col" colSpan={days.length + 1}>
                    <span className="group-label">{group.label}</span>
                    <span className="group-count">{groupRows.length}</span>
                    {group.note && <span className="group-note">{group.note}</span>}
                  </td>
                </tr>
                {groupRows.map((row) => (
                  <tr key={row.key}>
                    <th className="sticky-col row-head" scope="row">
                      <span className="row-label">{row.label}</span>
                      {row.sublabel && <span className="row-sub">{row.sublabel}</span>}
                    </th>
                    {row.cells.map((cell, index) => {
                      const day = days[index]
                      const className = `cell tone-${cell.tone}${
                        cell.locked ? ' cell-locked' : ''
                      }`
                      return (
                        <td
                          key={day}
                          className={className}
                          title={cell.locked ? `${cell.title ?? cell.text} (locked)` : cell.title}
                        >
                          {onCellClick && cell.clickable ? (
                            <button
                              type="button"
                              className="cell-button"
                              onClick={() => onCellClick(row, day)}
                              aria-label={`${row.label} on ${day}: ${cell.title ?? cell.text}. Edit.`}
                            >
                              {cell.text}
                              {cell.locked && <span className="cell-lock">•</span>}
                            </button>
                          ) : (
                            <span className="cell-text">
                              {cell.text}
                              {cell.locked && <span className="cell-lock">•</span>}
                            </span>
                          )}
                        </td>
                      )
                    })}
                  </tr>
                ))}
              </Fragment>
            )
          })}
        </tbody>
        <tfoot>
          {coverage ? (
            <>
              <tr className="foot-row">
                <th className="sticky-col" scope="row">
                  Required
                </th>
                {coverage.map((entry) => (
                  <td key={entry.day}>{entry.required}</td>
                ))}
              </tr>
              <tr className="foot-row">
                <th className="sticky-col" scope="row">
                  Covered
                </th>
                {coverage.map((entry) => (
                  <td key={entry.day}>{entry.covered}</td>
                ))}
              </tr>
              <tr className="foot-row foot-deficit">
                <th className="sticky-col" scope="row">
                  Deficit
                </th>
                {coverage.map((entry) => (
                  <td key={entry.day} className={entry.deficit > 0 ? 'foot-bad' : 'foot-ok'}>
                    {entry.deficit}
                  </td>
                ))}
              </tr>
            </>
          ) : (
            <tr className="foot-row">
              <th className="sticky-col" scope="row">
                Coverage
              </th>
              <td className="foot-note" colSpan={days.length}>
                {coverageNote ?? 'Coverage is visible to pod leads and administrators.'}
              </td>
            </tr>
          )}
        </tfoot>
      </table>
    </div>
  )
}
