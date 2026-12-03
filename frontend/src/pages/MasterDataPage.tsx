import { useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { api, errorMessage } from '../api/client'
import type { MasterData } from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { EntityDialog } from '../components/EntityDialog'
import type { FieldDef } from '../components/EntityDialog'
import { Banner } from '../components/Feedback'
import { formatDay, titleCase } from '../lib/format'

type Entity =
  | 'pod'
  | 'brand'
  | 'process'
  | 'employee'
  | 'assignment'
  | 'holiday'
  | 'brandProcess'
  | 'weeklyOff'

interface EditTarget {
  entity: Entity
  /** Absent for a create. */
  id?: number
  /** The employee whose policy is being set, for weekly-off rows. */
  employeeId?: number
  label: string
  initial: Record<string, string | number | boolean | null | undefined>
}

interface SectionProps {
  title: string
  count?: number
  action?: ReactNode
  children: ReactNode
}

function Section({ title, count, action, children }: SectionProps) {
  return (
    <details className="panel" open>
      <summary>
        {title}
        {count != null && <span className="muted">· {count}</span>}
      </summary>
      {action && <div className="panel-toolbar">{action}</div>}
      {children}
    </details>
  )
}

const SECTIONS: Record<Exclude<Entity, 'brandProcess' | 'weeklyOff'>, string> = {
  pod: 'pods',
  brand: 'brands',
  process: 'processes',
  employee: 'employees',
  assignment: 'assignments',
  holiday: 'holidays',
}

const ENTITY_LABELS: Record<Entity, string> = {
  pod: 'pod',
  brand: 'brand',
  process: 'process',
  employee: 'employee',
  assignment: 'assignment',
  holiday: 'holiday',
  brandProcess: 'brand-process rules',
  weeklyOff: 'weekly-off policy',
}

const STATUS_OPTIONS = ['LIVE', 'ONBOARDING', 'PAUSED'].map((value) => ({
  value,
  label: titleCase(value),
}))
const EMPLOYEE_STATUS_OPTIONS = ['ACTIVE', 'INACTIVE', 'BENCH'].map((value) => ({
  value,
  label: titleCase(value),
}))
const EMPLOYMENT_OPTIONS = ['FULL_TIME', 'PART_TIME', 'CONTRACT'].map((value) => ({
  value,
  label: titleCase(value),
}))
const HOLIDAY_TYPE_OPTIONS = ['NATIONAL', 'FESTIVAL', 'REGIONAL', 'COMPANY'].map((value) => ({
  value,
  label: titleCase(value),
}))
const WEEKLY_RULE_OPTIONS = ['ROLLING_7', 'ONE_PER_ISO_WEEK'].map((value) => ({
  value,
  label: titleCase(value),
}))

export function MasterDataPage() {
  const { me } = useAuth()
  const canAdmin = me?.role === 'ADMIN'

  const [data, setData] = useState<MasterData | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<{ kind: 'ok' | 'error'; text: string } | null>(null)
  const [target, setTarget] = useState<EditTarget | null>(null)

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

  const options = useMemo(() => {
    const employees =
      data?.employees.map((employee) => ({
        value: employee.id,
        label: `${employee.fullName} · ${employee.code}`,
      })) ?? []
    const pods =
      data?.pods.map((pod) => ({ value: pod.id, label: pod.name })) ?? []
    const brands =
      data?.brands.map((brand) => ({ value: brand.id, label: `${brand.code} · ${brand.name}` })) ?? []
    const calendars =
      data?.calendars.map((calendar) => ({
        value: calendar.id,
        label: `${calendar.code} · ${calendar.name}`,
      })) ?? []
    const brandProcesses =
      data?.brandProcesses.map((brandProcess) => ({
        value: brandProcess.id,
        label: `${brandProcess.brandName ?? 'Brand'} / ${brandProcess.processName ?? 'Process'}`,
      })) ?? []
    return { employees, pods, brands, calendars, brandProcesses }
  }, [data])

  const fields = useMemo<FieldDef[]>(() => {
    if (!target) {
      return []
    }
    switch (target.entity) {
      case 'pod':
        return [
          { key: 'name', label: 'Name', type: 'text', required: true },
          { key: 'description', label: 'Description', type: 'text' },
          { key: 'leadEmployeeId', label: 'Lead', type: 'select', options: options.employees },
        ]
      case 'brand':
        return [
          { key: 'code', label: 'Code', type: 'text', required: true },
          { key: 'name', label: 'Brand name', type: 'text', required: true },
          { key: 'owningPodId', label: 'Owning pod', type: 'select', options: options.pods },
          {
            key: 'timezone',
            label: 'Timezone',
            type: 'text',
            placeholder: 'Asia/Kolkata',
            hint: 'Leave blank to use Asia/Kolkata.',
          },
          { key: 'status', label: 'Status', type: 'select', options: STATUS_OPTIONS },
        ]
      case 'process':
        return [
          { key: 'code', label: 'Code', type: 'text', required: true },
          { key: 'name', label: 'Process name', type: 'text', required: true },
          { key: 'description', label: 'Description', type: 'text' },
        ]
      case 'employee':
        return [
          { key: 'code', label: 'Employee code', type: 'text', required: true },
          { key: 'fullName', label: 'Full name', type: 'text', required: true },
          { key: 'email', label: 'Email', type: 'text', required: true },
          { key: 'podId', label: 'Pod', type: 'select', required: true, options: options.pods },
          { key: 'roleTitle', label: 'Role title', type: 'text' },
          {
            key: 'employmentType',
            label: 'Employment type',
            type: 'select',
            options: EMPLOYMENT_OPTIONS,
          },
          {
            key: 'status',
            label: 'Status',
            type: 'select',
            options: EMPLOYEE_STATUS_OPTIONS,
          },
          { key: 'joinedOn', label: 'Joined on', type: 'date' },
        ]
      case 'assignment':
        return [
          {
            key: 'employeeId',
            label: 'Employee',
            type: 'select',
            required: true,
            options: options.employees,
          },
          {
            key: 'brandProcessId',
            label: 'Brand-process',
            type: 'select',
            required: true,
            options: options.brandProcesses,
          },
          {
            key: 'allocationPct',
            label: 'Allocation %',
            type: 'number',
            required: true,
            hint: '1–100. This is a planning signal, not a capacity input.',
          },
          { key: 'primary', label: 'Primary assignment', type: 'checkbox' },
          { key: 'effectiveFrom', label: 'Effective from', type: 'date', required: true },
          { key: 'effectiveTo', label: 'Effective to', type: 'date' },
        ]
      case 'holiday':
        return [
          { key: 'day', label: 'Day', type: 'date', required: true },
          { key: 'name', label: 'Holiday', type: 'text', required: true },
          { key: 'festivalGroup', label: 'Festival group', type: 'text' },
          {
            key: 'holidayType',
            label: 'Type',
            type: 'select',
            options: HOLIDAY_TYPE_OPTIONS,
          },
          {
            key: 'brandId',
            label: 'Applies to brand',
            type: 'select',
            options: options.brands,
            hint: 'Leave blank for a company-wide holiday.',
          },
        ]
      case 'brandProcess':
        return [
          {
            key: 'minHeadcount',
            label: 'Minimum headcount',
            type: 'number',
            hint: 'Required people on every open day.',
          },
          {
            key: 'priority',
            label: 'Priority',
            type: 'number',
            hint: 'Higher numbers are filled first.',
          },
          {
            key: 'operatingCalendarId',
            label: 'Operating calendar',
            type: 'select',
            options: options.calendars,
            hint: 'Leave blank to keep the current calendar.',
          },
          {
            key: 'active',
            label: 'Brand buys this process',
            type: 'checkbox',
            hint: 'Uncheck when the brand does not buy this process. Demand stops but assignments and history stay intact.',
          },
        ]
      case 'weeklyOff':
        return [
          ...(target.id == null
            ? [
                {
                  key: 'employeeId',
                  label: 'Employee',
                  type: 'select' as const,
                  required: true,
                  options: options.employees,
                },
              ]
            : []),
          {
            key: 'rule',
            label: 'Rule',
            type: 'select',
            options: WEEKLY_RULE_OPTIONS,
          },
          {
            key: 'offsPerWeek',
            label: 'Offs per week',
            type: 'number',
            required: true,
            hint: 'Between 1 and 3.',
          },
          {
            key: 'preferredDays',
            label: 'Preferred days',
            type: 'text',
            placeholder: 'SUN',
            hint: 'Three-letter codes, comma separated.',
          },
          { key: 'flexible', label: 'Flexible', type: 'checkbox' },
        ]
      default:
        return []
    }
  }, [target, options])

  async function submit(values: Record<string, unknown>) {
    if (!target) {
      return
    }
    let next: MasterData
    if (target.entity === 'weeklyOff') {
      const employeeId =
        target.employeeId ?? Number(values.employeeId ?? 0)
      if (!employeeId) {
        throw new Error('Choose an employee.')
      }
      next = await api.upsertWeeklyOff(employeeId, values)
    } else if (target.entity === 'brandProcess') {
      next = await api.updateMasterData('brand-processes', target.id ?? 0, values)
    } else {
      const section = SECTIONS[target.entity]
      next = target.id
        ? await api.updateMasterData(section, target.id, values)
        : await api.createMasterData(section, values)
    }
    setData(next)
    setNotice({ kind: 'ok', text: `${target.label} saved.` })
    setTarget(null)
  }

  async function remove(entity: Entity, id: number, label: string) {
    if (entity === 'brandProcess' || entity === 'weeklyOff') {
      return
    }
    if (!window.confirm(`Delete ${label}? This cannot be undone.`)) {
      return
    }
    try {
      await api.deleteMasterData(SECTIONS[entity], id)
      setData(await api.masterData())
      setNotice({ kind: 'ok', text: `${label} deleted.` })
    } catch (cause) {
      setNotice({ kind: 'error', text: errorMessage(cause) })
    }
  }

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

      {notice && (
        <Banner kind={notice.kind} onDismiss={() => setNotice(null)}>
          {notice.text}
        </Banner>
      )}

      <p className="grid-hint">
        {canAdmin
          ? 'You can add, edit and remove the records that drive the engine. Changes are audited and take effect the next time a roster is generated.'
          : 'This page shows exactly the slice of master data your role can see. Only an administrator can change it.'}
      </p>

      <Section
        title="Pods"
        count={data.pods.length}
        action={
          canAdmin && (
            <button
              type="button"
              className="btn small primary"
              onClick={() =>
                setTarget({ entity: 'pod', label: 'Pod', initial: {} })
              }
            >
              Add pod
            </button>
          )
        }
      >
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Pod</th>
                <th scope="col">Description</th>
                <th scope="col">Lead</th>
                {canAdmin && <th scope="col">Actions</th>}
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
                  {canAdmin && (
                    <td>
                      <div className="row-actions">
                        <button
                          type="button"
                          className="btn small"
                          onClick={() =>
                            setTarget({
                              entity: 'pod',
                              id: pod.id,
                              label: `Pod ${pod.name}`,
                              initial: {
                                name: pod.name,
                                description: pod.description,
                                leadEmployeeId: pod.leadEmployeeId,
                              },
                            })
                          }
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          className="btn small danger"
                          onClick={() => void remove('pod', pod.id, `Pod ${pod.name}`)}
                        >
                          Delete
                        </button>
                      </div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Section>

      <Section
        title="Brands"
        count={data.brands.length}
        action={
          canAdmin && (
            <button
              type="button"
              className="btn small primary"
              onClick={() =>
                setTarget({
                  entity: 'brand',
                  label: 'Brand',
                  initial: { status: 'LIVE', timezone: 'Asia/Kolkata' },
                })
              }
            >
              Add brand
            </button>
          )
        }
      >
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Code</th>
                <th scope="col">Brand</th>
                <th scope="col">Owning pod</th>
                <th scope="col">Timezone</th>
                <th scope="col">Status</th>
                {canAdmin && <th scope="col">Actions</th>}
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
                  {canAdmin && (
                    <td>
                      <div className="row-actions">
                        <button
                          type="button"
                          className="btn small"
                          onClick={() =>
                            setTarget({
                              entity: 'brand',
                              id: brand.id,
                              label: `Brand ${brand.name}`,
                              initial: {
                                code: brand.code,
                                name: brand.name,
                                owningPodId: brand.owningPodId,
                                timezone: brand.timezone,
                                status: brand.status,
                              },
                            })
                          }
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          className="btn small danger"
                          onClick={() => void remove('brand', brand.id, `Brand ${brand.name}`)}
                        >
                          Delete
                        </button>
                      </div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Section>

      <Section
        title="Processes"
        count={data.processes.length}
        action={
          canAdmin && (
            <button
              type="button"
              className="btn small primary"
              onClick={() =>
                setTarget({ entity: 'process', label: 'Process', initial: {} })
              }
            >
              Add process
            </button>
          )
        }
      >
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Code</th>
                <th scope="col">Process</th>
                <th scope="col">Description</th>
                {canAdmin && <th scope="col">Actions</th>}
              </tr>
            </thead>
            <tbody>
              {data.processes.map((process) => (
                <tr key={process.id}>
                  <td className="mono">{process.code}</td>
                  <td>{process.name}</td>
                  <td className="muted">{process.description ?? '—'}</td>
                  {canAdmin && (
                    <td>
                      <div className="row-actions">
                        <button
                          type="button"
                          className="btn small"
                          onClick={() =>
                            setTarget({
                              entity: 'process',
                              id: process.id,
                              label: `Process ${process.name}`,
                              initial: {
                                code: process.code,
                                name: process.name,
                                description: process.description,
                              },
                            })
                          }
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          className="btn small danger"
                          onClick={() =>
                            void remove('process', process.id, `Process ${process.name}`)
                          }
                        >
                          Delete
                        </button>
                      </div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Section>

      <Section title="Brand-processes and client rules" count={data.brandProcesses.length}>
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Brand</th>
                <th scope="col">Process</th>
                <th scope="col">Min headcount</th>
                <th scope="col">Priority</th>
                <th scope="col">Calendar</th>
                <th scope="col">Demand</th>
                {canAdmin && <th scope="col">Actions</th>}
              </tr>
            </thead>
            <tbody>
              {data.brandProcesses.map((brandProcess) => (
                <tr key={brandProcess.id}>
                  <td>{brandProcess.brandName ?? '—'}</td>
                  <td>{brandProcess.processName ?? '—'}</td>
                  <td>{brandProcess.minHeadcount ?? 0}</td>
                  <td>{brandProcess.priority ?? 0}</td>
                  <td className="muted">
                    {brandProcess.calendarName ?? brandProcess.calendarCode ?? '—'}
                  </td>
                  <td>
                    {brandProcess.active === false ? (
                      <span className="chip warn">Not bought</span>
                    ) : (
                      <span className="chip status-published">Active</span>
                    )}
                  </td>
                  {canAdmin && (
                    <td>
                      <button
                        type="button"
                        className="btn small"
                        onClick={() =>
                          setTarget({
                            entity: 'brandProcess',
                            id: brandProcess.id,
                            label: `${brandProcess.brandName ?? 'Brand'} / ${brandProcess.processName ?? 'Process'}`,
                            initial: {
                              minHeadcount: brandProcess.minHeadcount,
                              priority: brandProcess.priority,
                              active: brandProcess.active !== false,
                            },
                          })
                        }
                      >
                        Edit rules
                      </button>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Section>

      <Section
        title="Employees"
        count={data.employees.length}
        action={
          canAdmin && (
            <button
              type="button"
              className="btn small primary"
              onClick={() =>
                setTarget({ entity: 'employee', label: 'Employee', initial: {} })
              }
            >
              Add employee
            </button>
          )
        }
      >
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Code</th>
                <th scope="col">Name</th>
                <th scope="col">Pod</th>
                <th scope="col">Role</th>
                <th scope="col">Status</th>
                {canAdmin && <th scope="col">Actions</th>}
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
                  {canAdmin && (
                    <td>
                      <div className="row-actions">
                        <button
                          type="button"
                          className="btn small"
                          onClick={() =>
                            setTarget({
                              entity: 'employee',
                              id: employee.id,
                              label: `Employee ${employee.fullName}`,
                              initial: {
                                code: employee.code,
                                fullName: employee.fullName,
                                email: employee.email,
                                podId: employee.podId,
                                roleTitle: employee.roleTitle,
                                employmentType: employee.employmentType ?? 'FULL_TIME',
                                status: employee.status,
                                joinedOn: employee.joinedOn,
                              },
                            })
                          }
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          className="btn small danger"
                          onClick={() =>
                            void remove('employee', employee.id, `Employee ${employee.fullName}`)
                          }
                        >
                          Delete
                        </button>
                      </div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Section>

      <Section
        title="Assignments"
        count={data.assignments.length}
        action={
          canAdmin && (
            <button
              type="button"
              className="btn small primary"
              onClick={() =>
                setTarget({ entity: 'assignment', label: 'Assignment', initial: {} })
              }
            >
              Add assignment
            </button>
          )
        }
      >
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Employee</th>
                <th scope="col">Brand-process</th>
                <th scope="col">Allocation</th>
                <th scope="col">Primary</th>
                <th scope="col">Effective</th>
                {canAdmin && <th scope="col">Actions</th>}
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
                  {canAdmin && (
                    <td>
                      <div className="row-actions">
                        <button
                          type="button"
                          className="btn small"
                          onClick={() =>
                            setTarget({
                              entity: 'assignment',
                              id: assignment.id,
                              label: 'Assignment',
                              initial: {
                                employeeId: assignment.employeeId,
                                brandProcessId: assignment.brandProcessId,
                                allocationPct: assignment.allocationPct,
                                primary: assignment.primary,
                                effectiveFrom: assignment.effectiveFrom,
                                effectiveTo: assignment.effectiveTo,
                              },
                            })
                          }
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          className="btn small danger"
                          onClick={() => void remove('assignment', assignment.id, 'Assignment')}
                        >
                          Delete
                        </button>
                      </div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Section>

      <Section title="Operating calendars" count={data.calendars.length}>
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
      </Section>

      <Section
        title="Weekly-off policy"
        count={data.weeklyOffPolicies.length}
        action={
          canAdmin && (
            <button
              type="button"
              className="btn small primary"
              onClick={() =>
                setTarget({ entity: 'weeklyOff', label: 'Weekly-off policy', initial: {} })
              }
            >
              Set policy
            </button>
          )
        }
      >
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Employee</th>
                <th scope="col">Rule</th>
                <th scope="col">Offs per week</th>
                <th scope="col">Preferred days</th>
                <th scope="col">Flexible</th>
                {canAdmin && <th scope="col">Actions</th>}
              </tr>
            </thead>
            <tbody>
              {data.weeklyOffPolicies.map((policy) => (
                <tr key={policy.employeeId}>
                  <td>
                    {lookups.employeeById.get(policy.employeeId) ??
                      `Employee ${policy.employeeId}`}
                  </td>
                  <td className="mono">{policy.rule}</td>
                  <td>{policy.offsPerWeek}</td>
                  <td>{policy.preferredDays}</td>
                  <td>{policy.flexible ? 'Yes' : 'No'}</td>
                  {canAdmin && (
                    <td>
                      <button
                        type="button"
                        className="btn small"
                        onClick={() =>
                          setTarget({
                            entity: 'weeklyOff',
                            id: policy.employeeId,
                            employeeId: policy.employeeId,
                            label: `Weekly-off policy for ${
                              lookups.employeeById.get(policy.employeeId) ?? 'employee'
                            }`,
                            initial: {
                              rule: policy.rule,
                              offsPerWeek: policy.offsPerWeek,
                              preferredDays: policy.preferredDays,
                              flexible: policy.flexible,
                            },
                          })
                        }
                      >
                        Edit
                      </button>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Section>

      <Section
        title="Public holidays"
        count={data.holidays.length}
        action={
          canAdmin && (
            <button
              type="button"
              className="btn small primary"
              onClick={() =>
                setTarget({ entity: 'holiday', label: 'Holiday', initial: {} })
              }
            >
              Add holiday
            </button>
          )
        }
      >
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Day</th>
                <th scope="col">Holiday</th>
                <th scope="col">Type</th>
                <th scope="col">Festival group</th>
                <th scope="col">Applies to</th>
                {canAdmin && <th scope="col">Actions</th>}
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
                  {canAdmin && (
                    <td>
                      <div className="row-actions">
                        <button
                          type="button"
                          className="btn small"
                          onClick={() =>
                            setTarget({
                              entity: 'holiday',
                              id: holiday.id,
                              label: `Holiday ${holiday.name}`,
                              initial: {
                                day: holiday.day,
                                name: holiday.name,
                                festivalGroup: holiday.festivalGroup,
                                holidayType: holiday.holidayType,
                                brandId: holiday.brandId,
                              },
                            })
                          }
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          className="btn small danger"
                          onClick={() =>
                            void remove('holiday', holiday.id, `Holiday ${holiday.name}`)
                          }
                        >
                          Delete
                        </button>
                      </div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Section>

      {target && (
        <EntityDialog
          title={
            target.entity === 'weeklyOff'
              ? target.id == null
                ? 'Set weekly-off policy'
                : 'Edit weekly-off policy'
              : target.id == null
                ? `New ${ENTITY_LABELS[target.entity]}`
                : `Edit ${ENTITY_LABELS[target.entity]}`
          }
          subtitle={target.id != null || target.entity === 'weeklyOff' ? target.label : undefined}
          fields={fields}
          initial={target.initial}
          submitLabel={target.id == null ? 'Create' : 'Save'}
          onSubmit={submit}
          onClose={() => setTarget(null)}
        />
      )}
    </div>
  )
}
