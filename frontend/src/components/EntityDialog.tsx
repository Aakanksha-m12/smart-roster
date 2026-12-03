import { useState } from 'react'
import type { FormEvent } from 'react'
import { errorMessage } from '../api/client'
import { Modal } from './Modal'

export type FieldType =
  | 'text'
  | 'number'
  | 'date'
  | 'select'
  | 'checkbox'
  | 'textarea'
  | 'password'

export interface FieldDef {
  key: string
  label: string
  type: FieldType
  required?: boolean
  options?: Array<{ value: string | number; label: string }>
  placeholder?: string
  hint?: string
}

export type FormValues = Record<string, string>

interface EntityDialogProps {
  title: string
  subtitle?: string
  fields: FieldDef[]
  initial?: Record<string, string | number | boolean | null | undefined>
  submitLabel?: string
  onSubmit: (values: Record<string, unknown>) => Promise<void>
  onClose: () => void
}

function initialValues(
  fields: FieldDef[],
  initial: EntityDialogProps['initial'],
): FormValues {
  const values: FormValues = {}
  for (const field of fields) {
    const raw = initial?.[field.key]
    values[field.key] =
      raw == null ? (field.type === 'checkbox' ? 'false' : '') : String(raw)
  }
  return values
}

/**
 * A schema-driven form for the master-data tables.
 *
 * The same component renders every entity: each page passes the fields it may edit, so
 * the dialog can never send a column the API does not accept.
 */
export function EntityDialog({
  title,
  subtitle,
  fields,
  initial,
  submitLabel,
  onSubmit,
  onClose,
}: EntityDialogProps) {
  const [values, setValues] = useState<FormValues>(() => initialValues(fields, initial))
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  function setValue(key: string, value: string) {
    setValues((previous) => ({ ...previous, [key]: value }))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    for (const field of fields) {
      if (field.required && !values[field.key]?.trim()) {
        setError(`${field.label} is required.`)
        return
      }
    }
    const payload: Record<string, unknown> = {}
    for (const field of fields) {
      const raw = values[field.key] ?? ''
      if (field.type === 'checkbox') {
        payload[field.key] = raw === 'true'
      } else if (field.type === 'number') {
        payload[field.key] = raw.trim() === '' ? null : Number(raw)
      } else {
        payload[field.key] = raw.trim() === '' ? null : raw.trim()
      }
    }
    setSaving(true)
    setError(null)
    try {
      await onSubmit(payload)
    } catch (cause) {
      setError(errorMessage(cause))
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal
      title={title}
      subtitle={subtitle}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn ghost" onClick={onClose} disabled={saving}>
            Cancel
          </button>
          <button type="submit" form="entity-form" className="btn primary" disabled={saving}>
            {saving ? 'Saving…' : submitLabel ?? 'Save'}
          </button>
        </>
      }
    >
      <form id="entity-form" className="form" onSubmit={submit}>
        {error && <div className="form-error">{error}</div>}
        {fields.map((field) => (
          <label className="field" key={field.key}>
            <span>
              {field.label}
              {field.required ? ' *' : ''}
            </span>
            {field.type === 'select' ? (
              <select
                value={values[field.key] ?? ''}
                onChange={(event) => setValue(field.key, event.target.value)}
              >
                <option value="">—</option>
                {field.options?.map((option) => (
                  <option key={String(option.value)} value={String(option.value)}>
                    {option.label}
                  </option>
                ))}
              </select>
            ) : field.type === 'checkbox' ? (
              <input
                type="checkbox"
                checked={values[field.key] === 'true'}
                onChange={(event) =>
                  setValue(field.key, event.target.checked ? 'true' : 'false')
                }
              />
            ) : field.type === 'textarea' ? (
              <textarea
                rows={3}
                value={values[field.key] ?? ''}
                placeholder={field.placeholder}
                onChange={(event) => setValue(field.key, event.target.value)}
              />
            ) : (
              <input
                type={field.type}
                value={values[field.key] ?? ''}
                placeholder={field.placeholder}
                onChange={(event) => setValue(field.key, event.target.value)}
              />
            )}
            {field.hint && <small className="field-hint">{field.hint}</small>}
          </label>
        ))}
      </form>
    </Modal>
  )
}
