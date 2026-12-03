import type {
  AccountRequest,
  AccountResult,
  AccountRow,
  AccountUpdateRequest,
  AvailabilityPreview,
  AvailabilityRequest,
  AvailabilityResult,
  AvailabilityRow,
  CalendarImpact,
  CellEditRequest,
  CellEditResult,
  CompOffCredit,
  CompOffCreditRequest,
  CompOffRequest,
  CompOffSummary,
  ConflictReport,
  CoverageReport,
  GenerateResult,
  LeaveCreateRequest,
  LeaveDecisionResult,
  LeaveImpact,
  LeavePreview,
  LeaveRow,
  MasterData,
  Me,
  OffSwapPreview,
  OffSwapRequest,
  OffSwapResult,
  RepairResult,
  RosterSummary,
  RosterView,
  VersionDiff,
} from './types'

/**
 * A failed API call. The server always answers with RFC 7807 problem JSON, so the
 * message shown to the user is the server's `detail`, never a raw stack trace.
 */
export class ApiError extends Error {
  readonly status: number
  readonly title: string
  readonly detail: string
  readonly details: unknown
  readonly fieldErrors: Record<string, string>

  constructor(
    status: number,
    title: string,
    detail: string,
    details?: unknown,
    fieldErrors?: Record<string, string>,
  ) {
    super(detail || title)
    this.name = 'ApiError'
    this.status = status
    this.title = title
    this.detail = detail
    this.details = details
    this.fieldErrors = fieldErrors ?? {}
  }
}

export function errorMessage(cause: unknown): string {
  if (cause instanceof ApiError) {
    const fields = Object.values(cause.fieldErrors)
    if (fields.length > 0) {
      return fields.join(' ')
    }
    return cause.detail || cause.title
  }
  if (cause instanceof Error && cause.message) {
    return cause.message
  }
  return 'Something went wrong. Please try again.'
}

function readCookie(name: string): string | null {
  const prefix = `${name}=`
  for (const part of document.cookie.split(';')) {
    const trimmed = part.trim()
    if (!trimmed.startsWith(prefix)) {
      continue
    }
    const raw = trimmed.slice(prefix.length)
    try {
      return decodeURIComponent(raw)
    } catch {
      return raw
    }
  }
  return null
}

/**
 * The CSRF cookie is written by the first GET. Asking for it here means a mutation
 * issued immediately after a page load still carries a token instead of a 403.
 */
async function ensureCsrfCookie(): Promise<void> {
  if (readCookie('XSRF-TOKEN')) {
    return
  }
  await fetch('/api/auth/me', {
    credentials: 'include',
    headers: { Accept: 'application/json' },
  })
}

async function toApiError(response: Response): Promise<ApiError> {
  let title = response.statusText || 'Request failed'
  let detail = ''
  let details: unknown
  let fieldErrors: Record<string, string> = {}
  try {
    const body = (await response.json()) as Record<string, unknown>
    if (typeof body.title === 'string') {
      title = body.title
    }
    if (typeof body.detail === 'string') {
      detail = body.detail
    }
    details = body.details
    if (body.errors && typeof body.errors === 'object') {
      fieldErrors = body.errors as Record<string, string>
    }
  } catch {
    // A non-JSON error (proxy timeout, HTML error page) keeps the status text.
  }
  if (!detail) {
    detail = title
  }
  return new ApiError(response.status, title, detail, details, fieldErrors)
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase()
  const mutating = method !== 'GET' && method !== 'HEAD' && method !== 'OPTIONS'
  if (mutating) {
    await ensureCsrfCookie()
  }

  const headers = new Headers(init.headers)
  headers.set('Accept', 'application/json')
  if (init.body != null && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  if (mutating) {
    const token = readCookie('XSRF-TOKEN')
    if (token) {
      headers.set('X-XSRF-TOKEN', token)
    }
  }

  const response = await fetch(path, { ...init, method, headers, credentials: 'include' })
  if (!response.ok) {
    throw await toApiError(response)
  }
  if (response.status === 204) {
    return undefined as T
  }
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

function withVersion(path: string, version: number | null): string {
  if (version == null) {
    return path
  }
  return `${path}${path.includes('?') ? '&' : '?'}version=${version}`
}

function monthPath(month: string): string {
  return encodeURIComponent(month)
}

/** Downloads through fetch so the session cookie and CSRF rules still apply. */
export async function downloadFile(
  path: string,
  fallbackName: string,
  accept = '*/*',
): Promise<void> {
  const response = await fetch(path, {
    credentials: 'include',
    headers: { Accept: accept },
  })
  if (!response.ok) {
    throw await toApiError(response)
  }
  const blob = await response.blob()
  const disposition = response.headers.get('Content-Disposition') ?? ''
  const match = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(disposition)
  const filename = match ? decodeURIComponent(match[1]) : fallbackName

  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = filename
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  URL.revokeObjectURL(url)
}

export const api = {
  me: () => request<Me>('/api/auth/me'),

  login: (email: string, password: string) =>
    request<Me>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email, password }),
    }),

  logout: () => request<void>('/api/auth/logout', { method: 'POST' }),

  changePassword: (currentPassword: string, newPassword: string) =>
    request<void>('/api/auth/change-password', {
      method: 'POST',
      body: JSON.stringify({ currentPassword, newPassword }),
    }),

  listRosters: () => request<RosterSummary[]>('/api/rosters'),

  versions: (month: string) =>
    request<RosterSummary[]>(`/api/rosters/${monthPath(month)}/versions`),

  getRoster: (month: string, version: number | null) =>
    request<RosterView>(withVersion(`/api/rosters/${monthPath(month)}`, version)),

  coverage: (month: string, version: number | null) =>
    request<CoverageReport>(withVersion(`/api/rosters/${monthPath(month)}/coverage`, version)),

  conflicts: (month: string, version: number | null) =>
    request<ConflictReport>(withVersion(`/api/rosters/${monthPath(month)}/conflicts`, version)),

  generate: (month: string, seed?: number) =>
    request<GenerateResult>(`/api/rosters/${monthPath(month)}/generate`, {
      method: 'POST',
      body: JSON.stringify(seed == null ? {} : { seed }),
    }),

  editCell: (month: string, version: number | null, body: CellEditRequest) =>
    request<CellEditResult>(
      withVersion(`/api/rosters/${monthPath(month)}/cells`, version),
      { method: 'PATCH', body: JSON.stringify(body) },
    ),

  publish: (
    month: string,
    version: number | null,
    acknowledgeGaps = false,
    reason?: string,
  ) => {
    const params = new URLSearchParams()
    if (version != null) {
      params.set('version', String(version))
    }
    if (acknowledgeGaps) {
      params.set('acknowledgeGaps', 'true')
    }
    if (reason?.trim()) {
      params.set('reason', reason.trim())
    }
    const query = params.toString()
    return request<RosterSummary>(
      `/api/rosters/${monthPath(month)}/publish${query ? `?${query}` : ''}`,
      { method: 'POST' },
    )
  },

  repair: (month: string, fromVersion: number | null, reason?: string) => {
    const query = fromVersion == null ? '' : `?fromVersion=${fromVersion}`
    return request<RepairResult>(
      `/api/rosters/${monthPath(month)}/repair${query}`,
      { method: 'POST', body: JSON.stringify({ reason: reason ?? null }) },
    )
  },

  diff: (month: string, fromVersion?: number | null, toVersion?: number | null) => {
    const params = new URLSearchParams()
    if (fromVersion != null) {
      params.set('fromVersion', String(fromVersion))
    }
    if (toVersion != null) {
      params.set('toVersion', String(toVersion))
    }
    const query = params.toString()
    return request<VersionDiff>(
      `/api/rosters/${monthPath(month)}/diff${query ? `?${query}` : ''}`,
    )
  },

  exportCsvUrl: (month: string, version: number | null) =>
    withVersion(`/api/rosters/${monthPath(month)}/export.csv`, version),

  exportXlsxUrl: (month: string, version: number | null) =>
    withVersion(`/api/rosters/${monthPath(month)}/export.xlsx`, version),

  masterData: () => request<MasterData>('/api/master-data'),

  createMasterData: (section: string, body: Record<string, unknown>) =>
    request<MasterData>(`/api/master-data/${section}`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  updateMasterData: (section: string, id: number, body: Record<string, unknown>) =>
    request<MasterData>(`/api/master-data/${section}/${id}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),

  deleteMasterData: (section: string, id: number) =>
    request<void>(`/api/master-data/${section}/${id}`, { method: 'DELETE' }),

  deleteCoverageOverride: (brandProcessId: number, day: string) =>
    request<void>(
      `/api/master-data/coverage-overrides/${brandProcessId}/${encodeURIComponent(day)}`,
      { method: 'DELETE' },
    ),

  calendarImpact: (calendarId: number) =>
    request<CalendarImpact>(`/api/master-data/operating-calendars/${calendarId}/impact`),

  upsertWeeklyOff: (employeeId: number, body: Record<string, unknown>) =>
    request<MasterData>(`/api/master-data/weekly-off/${employeeId}`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),

  leave: (month: string) => request<LeaveRow[]>(`/api/leave?month=${monthPath(month)}`),

  leaveImpact: (month: string) =>
    request<LeaveImpact>(`/api/leave/impact?month=${monthPath(month)}`),

  previewLeave: (body: LeaveCreateRequest) =>
    request<LeavePreview>('/api/leave/preview', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  createLeave: (body: LeaveCreateRequest) =>
    request<LeaveRow>('/api/leave', { method: 'POST', body: JSON.stringify(body) }),

  decideLeave: (id: number, status: 'APPROVED' | 'REJECTED', note?: string) =>
    request<LeaveDecisionResult>(`/api/leave/${id}`, {
      method: 'PATCH',
      body: JSON.stringify({ status, note: note?.trim() ? note.trim() : null }),
    }),

  offSwapPreview: (month: string, version: number | null, body: OffSwapRequest) =>
    request<OffSwapPreview>(
      withVersion(`/api/rosters/${monthPath(month)}/off-swap/preview`, version),
      { method: 'POST', body: JSON.stringify(body) },
    ),

  offSwap: (month: string, version: number | null, body: OffSwapRequest) =>
    request<OffSwapResult>(
      withVersion(`/api/rosters/${monthPath(month)}/off-swap`, version),
      { method: 'POST', body: JSON.stringify(body) },
    ),

  takeCompOff: (month: string, version: number | null, body: CompOffRequest) =>
    request<CellEditResult>(
      withVersion(`/api/rosters/${monthPath(month)}/comp-off`, version),
      { method: 'POST', body: JSON.stringify(body) },
    ),

  compOffCredits: () => request<CompOffCredit[]>('/api/comp-off'),

  compOffSummary: (employeeId: number) =>
    request<CompOffSummary>(`/api/comp-off/${employeeId}`),

  grantCompOffCredit: (body: CompOffCreditRequest) =>
    request<CompOffCredit>('/api/comp-off/credits', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  availability: (month: string) =>
    request<AvailabilityRow[]>(`/api/availability?month=${monthPath(month)}`),

  previewAvailability: (body: AvailabilityRequest) =>
    request<AvailabilityPreview>('/api/availability/preview', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  createAvailability: (body: AvailabilityRequest) =>
    request<AvailabilityResult>('/api/availability', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  updateAvailability: (id: number, body: AvailabilityRequest) =>
    request<AvailabilityResult>(`/api/availability/${id}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),

  deleteAvailability: (id: number) =>
    request<void>(`/api/availability/${id}`, { method: 'DELETE' }),

  accounts: () => request<AccountRow[]>('/api/accounts'),

  createAccount: (body: AccountRequest) =>
    request<AccountResult>('/api/accounts', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  updateAccount: (id: number, body: AccountUpdateRequest) =>
    request<AccountRow>(`/api/accounts/${id}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),

  resetAccountPassword: (id: number, password?: string | null) =>
    request<AccountResult>(`/api/accounts/${id}/reset-password`, {
      method: 'POST',
      body: JSON.stringify({ password: password?.trim() ? password.trim() : null }),
    }),
}

export type { ConflictReport }
