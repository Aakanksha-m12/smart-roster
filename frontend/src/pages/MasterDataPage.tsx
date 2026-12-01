import { useEffect, useMemo, useState } from 'react'
import { api, errorMessage } from '../api/client'
import type { MasterData } from '../api/types'
import { Banner } from '../components/Feedback'
import { formatDay, titleCase } from '../lib/format'

export function MasterDataPage() {
  const [data, setData] = useState<MasterData | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    api
      .masterData()
      .then((next) => {
        if (!cancelled) {
          setData(next)
        }
      })
      .catch((cause) => {
        if (!cancelled) {
          setError(errorMessage(cause))
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false)
        }
      })
    return () => {
      cancelled = true
    }
  }, [])

  const lookups = useMemo(() => {
    const podById = new Map(data?.pods.map((pod) => [pod.id, pod.name]) ?? [])
    const brandById = new Map(data?.brands.map((brand) => [brand.id, brand.name]) ?? [])
    const processById = new Map(
      data?.processes.map((process) => [process.id, process.name]) ?? [],
    )
    const employeeById = new Map(
      data?.employees.map((employee) => [employee.id, employee.fullName]) ?? [],
    )
    const brandProcessById = new Map(
      data?.brandProcesses.map((brandProcess) => [
        brandProcess.id,
        `${brandProcess.brandName ?? 'Brand'} / ${brandProcess.processName ?? 'Process'}`,
      ]) ?? [],
    )
    return { podById, brandById, processById, employeeById, brandProcessById }
  }, [data])

  if (loading) {
    return <div className="page-loading">Loading master data…</div>
  }

  if (error) {
    return (
      <Banner kind="error" onDismiss={() => setError(null)}>
        {error}
      </Banner>
    )
  }

  if (!data) {
    return null
  }

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>Master data</h1>
          <div className="meta-row">
            <span>{data.employees.length} employees</span>
            <span>{data.brandProcesses.length} brand-processes</span>
            <span>{data.assignments.length} assignments</span>
          </div>
        </div>
      </div>

      <p className="grid-hint">
        This page shows exactly the slice of master data your role can see. The same visibility
        rules drive the roster, coverage and CSV export.
      </p>

      <details className="panel" open>
        <summary>Pods</summary>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Pod</th>
                <th scope="col">Description</th>
                <th scope="col">Lead</th>
              </tr>
            </thead>
            <tbody>
              {data.pods.map((pod) => (
                <tr key={pod.id}>
                  <td>{pod.name}</td>
                  <td className="muted">{pod.description ?? '—'}</td>
                  <td>
                    {pod.leadEmployeeId
                      ? lookups.employeeById.get(pod.leadEmployeeId) ?? '—'
                      : '—'}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>

      <details className="panel">
        <summary>Brands</summary>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Code</th>
                <th scope="col">Brand</th>
                <th scope="col">Owning pod</th>
                <th scope="col">Timezone</th>
                <th scope="col">Status</th>
              </tr>
            </thead>
            <tbody>
              {data.brands.map((brand) => (
                <tr key={brand.id}>
                  <td className="mono">{brand.code}</td>
                  <td>{brand.name}</td>
                  <td>{brand.owningPodId ? lookups.podById.get(brand.owningPodId) ?? '—' : '—'}</td>
                  <td>{brand.timezone ?? '—'}</td>
                  <td>
                    <span className="chip">{brand.status}</span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>

      <details className="panel">
        <summary>Processes</summary>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Code</th>
                <th scope="col">Process</th>
                <th scope="col">Description</th>
              </tr>
            </thead>
            <tbody>
              {data.processes.map((process) => (
                <tr key={process.id}>
                  <td className="mono">{process.code}</td>
                  <td>{process.name}</td>
                  <td className="muted">{process.description ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>

      <details className="panel">
        <summary>Brand-processes and client rules</summary>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Brand</th>
                <th scope="col">Process</th>
                <th scope="col">Min headcount</th>
                <th scope="col">Priority</th>
                <th scope="col">Calendar</th>
              </tr>
            </thead>
            <tbody>
              {data.brandProcesses.map((brandProcess) => (
                <tr key={brandProcess.id}>
                  <td>{brandProcess.brandName ?? '—'}</td>
                  <td>{brandProcess.processName ?? '—'}</td>
                  <td>{brandProcess.minHeadcount ?? 0}</td>
                  <td>{brandProcess.priority ?? 0}</td>
                  <td className="muted">{brandProcess.calendarName ?? brandProcess.calendarCode ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>

      <details className="panel">
        <summary>Employees</summary>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Code</th>
                <th scope="col">Name</th>
                <th scope="col">Pod</th>
                <th scope="col">Role</th>
                <th scope="col">Status</th>
              </tr>
            </thead>
            <tbody>
              {data.employees.map((employee) => (
                <tr key={employee.id}>
                  <td className="mono">{employee.code}</td>
                  <td>{employee.fullName}</td>
                  <td>{employee.podName ?? '—'}</td>
                  <td className="muted">{employee.roleTitle ?? '—'}</td>
                  <td>
                    <span className={`chip employee-${employee.status.toLowerCase()}`}>
                      {titleCase(employee.status)}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>

      <details className="panel">
        <summary>Assignments</summary>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Employee</th>
                <th scope="col">Brand-process</th>
                <th scope="col">Allocation</th>
                <th scope="col">Primary</th>
                <th scope="col">Effective</th>
              </tr>
            </thead>
            <tbody>
              {data.assignments.map((assignment) => (
                <tr key={assignment.id}>
                  <td>{lookups.employeeById.get(assignment.employeeId) ?? '—'}</td>
                  <td>{lookups.brandProcessById.get(assignment.brandProcessId) ?? '—'}</td>
                  <td>{assignment.allocationPct}%</td>
                  <td>{assignment.primary ? 'Yes' : 'No'}</td>
                  <td className="muted">
                    {formatDay(assignment.effectiveFrom)} →{' '}
                    {assignment.effectiveTo ? formatDay(assignment.effectiveTo) : 'open'}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>

      <details className="panel">
        <summary>Operating calendars</summary>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Code</th>
                <th scope="col">Calendar</th>
                <th scope="col">Weekday mask</th>
                <th scope="col">Works on public holidays</th>
              </tr>
            </thead>
            <tbody>
              {data.calendars.map((calendar) => (
                <tr key={calendar.id}>
                  <td className="mono">{calendar.code}</td>
                  <td>{calendar.name}</td>
                  <td className="mono">{calendar.weekdayMask}</td>
                  <td>{calendar.worksOnPublicHoliday ? 'Yes' : 'No'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>

      <details className="panel">
        <summary>Weekly-off policy</summary>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Employee</th>
                <th scope="col">Rule</th>
                <th scope="col">Offs per week</th>
                <th scope="col">Preferred days</th>
                <th scope="col">Flexible</th>
              </tr>
            </thead>
            <tbody>
              {data.weeklyOffPolicies.map((policy) => (
                <tr key={policy.employeeId}>
                  <td>{lookups.employeeById.get(policy.employeeId) ?? `Employee ${policy.employeeId}`}</td>
                  <td className="mono">{policy.rule}</td>
                  <td>{policy.offsPerWeek}</td>
                  <td>{policy.preferredDays}</td>
                  <td>{policy.flexible ? 'Yes' : 'No'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>

      <details className="panel">
        <summary>Public holidays</summary>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Day</th>
                <th scope="col">Holiday</th>
                <th scope="col">Type</th>
                <th scope="col">Festival group</th>
                <th scope="col">Applies to</th>
              </tr>
            </thead>
            <tbody>
              {data.holidays.map((holiday) => (
                <tr key={holiday.id}>
                  <td>{formatDay(holiday.day)}</td>
                  <td>{holiday.name}</td>
                  <td>{holiday.holidayType}</td>
                  <td>{holiday.festivalGroup ?? '—'}</td>
                  <td>{holiday.brandId ? lookups.brandById.get(holiday.brandId) ?? '—' : 'Company-wide'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </div>
  )
}
