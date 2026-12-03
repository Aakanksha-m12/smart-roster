import { useCallback, useEffect, useMemo, useState } from 'react'
import { api, errorMessage } from '../api/client'
import type { AccountRow, MasterData, Role } from '../api/types'
import { EntityDialog } from '../components/EntityDialog'
import type { FieldDef } from '../components/EntityDialog'
import { Banner, EmptyState } from '../components/Feedback'
import { Modal } from '../components/Modal'
import { formatDateTime, titleCase } from '../lib/format'

type Mode = 'create' | 'edit' | 'reset'

interface Target {
  mode: Mode
  account?: AccountRow
}

const ROLE_OPTIONS = (['ADMIN', 'POD_LEAD', 'EMPLOYEE'] as Role[]).map((role) => ({
  value: role,
  label: titleCase(role),
}))

export function AccountsPage() {
  const [accounts, setAccounts] = useState<AccountRow[]>([])
  const [master, setMaster] = useState<MasterData | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<{ kind: 'ok' | 'error'; text: string } | null>(null)
  const [target, setTarget] = useState<Target | null>(null)
  const [temporary, setTemporary] = useState<{ email: string; password: string } | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      setAccounts(await api.accounts())
    } catch (cause) {
      setError(errorMessage(cause))
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void load()
    let cancelled = false
    api
      .masterData()
      .then((data) => {
        if (!cancelled) {
          setMaster(data)
        }
      })
      .catch(() => undefined)
    return () => {
      cancelled = true
    }
  }, [load])

  const options = useMemo(() => {
    const pods =
      master?.pods.map((pod) => ({ value: pod.id, label: pod.name })) ?? []
    const employees =
      master?.employees.map((employee) => ({
        value: employee.id,
        label: `${employee.fullName} · ${employee.code}`,
      })) ?? []
    return { pods, employees }
  }, [master])

  const fields = useMemo<FieldDef[]>(() => {
    if (!target) {
      return []
    }
    if (target.mode === 'reset') {
      return [
        {
          key: 'password',
          label: 'New temporary password',
          type: 'password',
          hint: 'Leave blank to generate a strong one. It is shown once and must be changed on first login.',
        },
      ]
    }
    const shared: FieldDef[] = [
      { key: 'displayName', label: 'Display name', type: 'text', required: true },
      { key: 'role', label: 'Role', type: 'select', required: true, options: ROLE_OPTIONS },
      {
        key: 'podId',
        label: 'Pod',
        type: 'select',
        options: options.pods,
        hint: 'Required for a pod lead. An employee account derives the pod from the employee.',
      },
      {
        key: 'employeeId',
        label: 'Employee',
        type: 'select',
        options: options.employees,
        hint: 'Required for an employee account. One login per employee.',
      },
    ]
    if (target.mode === 'create') {
      return [
        { key: 'email', label: 'Email', type: 'text', required: true },
        ...shared,
        {
          key: 'password',
          label: 'Temporary password',
          type: 'password',
          hint: 'Leave blank to generate a strong one. It is shown once.',
        },
      ]
    }
    return [
      ...shared,
      { key: 'enabled', label: 'Account enabled', type: 'checkbox' },
    ]
  }, [target, options])

  const initial = useMemo(() => {
    if (!target) {
      return {}
    }
    if (target.mode === 'create') {
      return { role: 'EMPLOYEE', enabled: true }
    }
    const account = target.account
    return {
      displayName: account?.displayName,
      role: account?.role,
      podId: account?.podId,
      employeeId: account?.employeeId,
      enabled: account?.enabled ? 'true' : 'false',
    }
  }, [target])

  async function submit(values: Record<string, unknown>) {
    if (!target) {
      return
    }
    if (target.mode === 'create') {
      const result = await api.createAccount({
        email: String(values.email ?? '').trim(),
        displayName: String(values.displayName ?? '').trim(),
        role: String(values.role ?? 'EMPLOYEE') as Role,
        podId: values.podId == null ? null : Number(values.podId),
        employeeId: values.employeeId == null ? null : Number(values.employeeId),
        password: values.password ? String(values.password) : null,
      })
      setTarget(null)
      if (result.temporaryPassword) {
        setTemporary({ email: result.account.email, password: result.temporaryPassword })
      } else {
        setNotice({ kind: 'ok', text: `Account created for ${result.account.email}.` })
      }
      await load()
      return
    }
    if (target.mode === 'edit' && target.account) {
      await api.updateAccount(target.account.id, {
        displayName: String(values.displayName ?? '').trim(),
        role: String(values.role ?? 'EMPLOYEE') as Role,
        podId: values.podId == null ? null : Number(values.podId),
        employeeId: values.employeeId == null ? null : Number(values.employeeId),
        enabled: values.enabled === true,
      })
      setTarget(null)
      setNotice({ kind: 'ok', text: 'Account updated. Disabling or re-scoping it also revoked its sessions.' })
      await load()
      return
    }
    if (target.mode === 'reset' && target.account) {
      const result = await api.resetAccountPassword(
        target.account.id,
        values.password ? String(values.password) : null,
      )
      setTarget(null)
      if (result.temporaryPassword) {
        setTemporary({ email: result.account.email, password: result.temporaryPassword })
      } else {
        setNotice({ kind: 'ok', text: `Password reset for ${result.account.email}.` })
      }
      await load()
    }
  }

  if (loading && accounts.length === 0) {
    return <div className="page-loading">Loading accounts…</div>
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
          <h1>Accounts</h1>
          <div className="meta-row">
            <span>{accounts.length} login account(s)</span>
            <span>
              There is no public sign-up. Create an account here and hand over the temporary
              password; the owner must change it on first login.
            </span>
          </div>
        </div>
        <div className="page-actions">
          <button type="button" className="btn ghost" onClick={() => void load()}>
            Refresh
          </button>
          <button
            type="button"
            className="btn primary"
            onClick={() => setTarget({ mode: 'create' })}
          >
            Create account
          </button>
        </div>
      </div>

      {notice && (
        <Banner kind={notice.kind} onDismiss={() => setNotice(null)}>
          {notice.text}
        </Banner>
      )}

      {accounts.length === 0 ? (
        <EmptyState title="No accounts">
          The bootstrap administrator is created from the environment on an empty database.
          Use this screen to add pod leads and employee logins.
        </EmptyState>
      ) : (
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Name</th>
                <th scope="col">Email</th>
                <th scope="col">Role</th>
                <th scope="col">Pod</th>
                <th scope="col">Employee</th>
                <th scope="col">Status</th>
                <th scope="col">Last login</th>
                <th scope="col">Actions</th>
              </tr>
            </thead>
            <tbody>
              {accounts.map((account) => (
                <tr key={account.id}>
                  <td>{account.displayName}</td>
                  <td>{account.email}</td>
                  <td>{titleCase(account.role)}</td>
                  <td>{account.podName ?? '—'}</td>
                  <td>{account.employeeName ?? '—'}</td>
                  <td>
                    <span className={`chip ${account.enabled ? '' : 'warn'}`}>
                      {account.enabled ? 'Enabled' : 'Disabled'}
                    </span>
                    {account.mustChangePassword && (
                      <span className="chip warn inline">Must change password</span>
                    )}
                  </td>
                  <td className="muted">
                    {account.lastLoginAt ? formatDateTime(account.lastLoginAt) : 'Never'}
                  </td>
                  <td>
                    <div className="row-actions">
                      <button
                        type="button"
                        className="btn small"
                        onClick={() => setTarget({ mode: 'edit', account })}
                      >
                        Edit
                      </button>
                      <button
                        type="button"
                        className="btn small"
                        onClick={() => setTarget({ mode: 'reset', account })}
                      >
                        Reset password
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {target && (
        <EntityDialog
          title={
            target.mode === 'create'
              ? 'Create account'
              : target.mode === 'edit'
                ? `Edit ${target.account?.email ?? 'account'}`
                : `Reset password for ${target.account?.email ?? 'account'}`
          }
          subtitle={
            target.mode === 'reset'
              ? 'Every active session for this account is revoked immediately.'
              : 'Roles are enforced on the server; the UI only reflects them.'
          }
          fields={fields}
          initial={initial}
          submitLabel={
            target.mode === 'create'
              ? 'Create account'
              : target.mode === 'edit'
                ? 'Save changes'
                : 'Reset password'
          }
          onSubmit={submit}
          onClose={() => setTarget(null)}
        />
      )}

      {temporary && (
        <Modal
          title="Temporary password"
          subtitle={`Shown once for ${temporary.email}. It is not stored in clear text.`}
          onClose={() => setTemporary(null)}
          footer={
            <button type="button" className="btn primary" onClick={() => setTemporary(null)}>
              I have copied it
            </button>
          }
        >
          <p>
            Share this password with the account owner through a secure channel. They must
            change it on first login.
          </p>
          <pre className="temporary-password">{temporary.password}</pre>
        </Modal>
      )}
    </div>
  )
}
