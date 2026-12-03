/** Shapes returned by the Spring API. Optional fields are omitted by the server's
 *  non-null serialisation, so they are marked optional here rather than nullable. */

export type Role = 'ADMIN' | 'POD_LEAD' | 'EMPLOYEE'
export type DayStatus =
  | 'WORKING'
  | 'WEEKLY_OFF'
  | 'PUBLIC_HOLIDAY'
  | 'LEAVE'
  | 'COMP_OFF'
  | 'UNAVAILABLE'
  | 'CLOSED'
  | 'IDLE_AVAILABLE'
  /** Only seen on rosters written before the status split. */
  | 'NOT_SCHEDULED'
export type RosterStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
export type Severity = 'BLOCKER' | 'HIGH' | 'MEDIUM' | 'LOW'

export interface Me {
  authenticated: boolean
  id?: number
  email?: string
  displayName?: string
  role?: Role
  podId?: number
  employeeId?: number
  mustChangePassword: boolean
  csrfToken?: string
  csrfHeader?: string
}

export interface CoverageSummary {
  required: number
  covered: number
  deficit: number
  openSlots: number
  gapDays: number
}

export interface RosterSummary {
  id: number
  month: string
  version: number
  status: RosterStatus
  score?: number
  gapLowerBound?: number
  rowVersion: number
  generatedAt?: string
  publishedAt?: string
}

export interface EmployeeRow {
  id: number
  code: string
  fullName: string
  podId: number
  podName?: string
  roleTitle?: string
  status: string
  /** Brands this person can currently serve, ready to display in a row sublabel. */
  brands?: string
  /** Only present when an administrator reads master data. */
  email?: string
  employmentType?: string
  joinedOn?: string
}

export interface BrandProcessRow {
  id: number
  brandId: number
  brandCode?: string
  brandName?: string
  processId: number
  processCode?: string
  processName?: string
  minHeadcount?: number
  priority?: number
  calendarCode?: string
  calendarName?: string
  /** False when the brand does not buy this process; no demand is created. */
  active?: boolean
}

export interface CellRow {
  employeeId: number
  day: string
  status: DayStatus
  brandProcessId?: number
  /** True when the person helped a process they are not assigned to. */
  relief?: boolean
  /** A repair keeps a locked cell exactly as a manager left it. */
  locked?: boolean
  note?: string
}

export interface RosterView {
  id: number
  month: string
  version: number
  status: RosterStatus
  score?: number
  gapLowerBound?: number
  seed?: number
  configHash?: string
  configDrift?: boolean
  rowVersion: number
  generatedAt?: string
  publishedAt?: string
  days: string[]
  employees: EmployeeRow[]
  brandProcesses: BrandProcessRow[]
  cells: CellRow[]
  coverage?: CoverageSummary
}

export interface CoverageRow {
  brandProcessId: number
  brandCode?: string
  brandName?: string
  processCode?: string
  processName?: string
  day: string
  required: number
  covered: number
  deficit: number
}

export interface BrandProcessCoverage {
  brandProcessId: number
  label: string
  required: number
  covered: number
  deficit: number
  openDays: number
  gapDays: number
}

export interface CoverageReport {
  rosterId: number
  month: string
  version: number
  summary: CoverageSummary
  rows: CoverageRow[]
  byBrandProcess: BrandProcessCoverage[]
}

export interface ConflictDto {
  type: string
  severity: Severity
  day?: string
  employeeId?: number
  employeeName?: string
  brandProcessId?: number
  brandProcessLabel?: string
  count: number
  message: string
  suggestion?: string
  blocker: boolean
}

export interface ConflictSummary {
  total: number
  blockers: number
  high: number
  medium: number
  low: number
}

export interface ConflictReport {
  rosterId: number
  month: string
  version: number
  configDrift: boolean
  summary: ConflictSummary
  conflicts: ConflictDto[]
}

export interface GenerateResult {
  rosterId: number
  month: string
  version: number
  seed: number
  dayRows: number
  coverageRows: number
  score: number
  gapLowerBound?: number
  uncoveredPersonDays: number
}

export interface CellEditRequest {
  employeeId: number
  day: string
  status: DayStatus
  brandProcessId: number | null
  rowVersion: number
  note?: string | null
}

export interface CellEditResult {
  cell: CellRow
  coverage: CoverageSummary
  rowVersion: number
  conflicts: ConflictDto[]
}

export interface PodRow {
  id: number
  name: string
  description?: string
  leadEmployeeId?: number
}

export interface BrandRow {
  id: number
  code: string
  name: string
  owningPodId?: number
  timezone?: string
  status: string
}

export interface ProcessRow {
  id: number
  code: string
  name: string
  description?: string
}

export interface CalendarRow {
  id: number
  code: string
  name: string
  weekdayMask: number
  worksOnPublicHoliday: boolean
}

export interface AssignmentRow {
  id: number
  employeeId: number
  brandProcessId: number
  allocationPct: number
  primary: boolean
  effectiveFrom: string
  effectiveTo?: string
}

export interface WeeklyOffRow {
  employeeId: number
  rule: string
  offsPerWeek: number
  preferredDays: string
  flexible: boolean
}

export interface HolidayRow {
  id: number
  day: string
  name: string
  festivalGroup?: string
  holidayType: string
  brandId?: number
}

export interface MasterData {
  pods: PodRow[]
  brands: BrandRow[]
  processes: ProcessRow[]
  brandProcesses: BrandProcessRow[]
  employees: EmployeeRow[]
  assignments: AssignmentRow[]
  calendars: CalendarRow[]
  weeklyOffPolicies: WeeklyOffRow[]
  holidays: HolidayRow[]
}

export interface LeaveRow {
  id: number
  employeeId: number
  employeeName?: string
  podId?: number
  podName?: string
  leaveType: string
  fromDate: string
  toDate: string
  reason?: string
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'ESCALATED'
  requestedAt?: string
  decidedAt?: string
  decisionNote?: string
  overrideBlocker?: boolean
}

export interface LeaveCreateRequest {
  employeeId?: number | null
  leaveType: string
  fromDate: string
  toDate: string
  reason?: string | null
}

export interface LeavePreview {
  employeeId: number
  fromDate: string
  toDate: string
  calendarDays: number
  weekdays: number
  months: string[]
  scheduledWorkingDays: number
  coverageAtRisk: number
  affectedBrandProcesses: string[]
  rosterExists: boolean
  publishedOverlap: boolean
  regenerationRecommended: boolean
  warnings: string[]
}

export interface LeaveDecisionResult {
  leave: LeaveRow
  regenerationRecommended: boolean
}

export interface OffSwapRequest {
  employeeId: number
  fromDay: string
  toDay: string
  rowVersion?: number | null
  note?: string | null
}

export interface OffSwapPreview {
  feasible: boolean
  reason?: string
  brandProcessId?: number
  brandProcessLabel?: string
  warnings: string[]
}

export interface OffSwapResult {
  cells: CellRow[]
  coverage: CoverageSummary
  rowVersion: number
  conflicts: ConflictDto[]
}

export interface CompOffRequest {
  employeeId: number
  day: string
  rowVersion?: number | null
  note?: string | null
}

export interface CompOffCreditRequest {
  employeeId: number
  earnedOn: string
  expiresOn?: string | null
  note?: string | null
}

export interface CompOffCredit {
  id: number
  employeeId: number
  employeeName?: string
  earnedOn: string
  status: 'EARNED' | 'AVAILED' | 'EXPIRED' | 'REVOKED'
  availedOn?: string
  expiresOn?: string
  note?: string
}

export interface CompOffSummary {
  employeeId: number
  available: number
  credits: CompOffCredit[]
}

export interface EmployeeLeaveImpact {
  employeeId: number
  employeeName?: string
  podId?: number
  podName?: string
  approvedDays: number
  pendingDays: number
  requests: LeaveRow[]
}

export interface LeaveImpact {
  month: string
  approvedPersonDays: number
  pendingPersonDays: number
  employees: EmployeeLeaveImpact[]
}

// ------------------------------------------------------------ repair and diff

export interface RepairRequest {
  reason?: string | null
  seed?: number
}

export interface DiffCell {
  employeeId: number
  employeeName?: string
  day: string
  beforeStatus?: DayStatus
  afterStatus?: DayStatus
  beforeBrandProcessId?: number
  afterBrandProcessId?: number
  change: 'ADDED' | 'REMOVED' | 'STATUS_CHANGED' | 'PROCESS_CHANGED'
}

export interface VersionDiff {
  beforeRosterId: number
  beforeVersion: number
  afterRosterId: number
  afterVersion: number
  beforeCoverage: CoverageSummary
  afterCoverage: CoverageSummary
  changedCells: number
  changes: DiffCell[]
  summary: string[]
  afterConflicts: ConflictSummary
}

export interface RepairResult {
  roster: RosterSummary
  diff: VersionDiff
}

// -------------------------------------------------------------- master data

export interface BrandProcessCreateRequest {
  brandId: number
  processId: number
  operatingCalendarId: number
  minHeadcount?: number
  priority?: number
}

export interface CoverageOverrideRequest {
  brandProcessId: number
  day: string
  requiredHeadcount: number
  reason?: string | null
}

export interface EligibilityRequest {
  employeeId: number
  processId: number
  level?: string
}

export interface OperatingCalendarRequest {
  code: string
  name: string
  weekdayMask: number
  worksOnPublicHoliday?: boolean
}

export interface CalendarImpact {
  calendarId: number
  code: string
  name: string
  brandProcessCount: number
  brandProcessIds: number[]
  publishedWorkingDays: number
  warnings: string[]
}

// ---------------------------------------------------------- availability

export interface AvailabilityRow {
  id: number
  employeeId: number
  employeeName?: string
  podId?: number
  podName?: string
  fromDate: string
  toDate: string
  kind: string
  note?: string
  days: number
}

export interface AvailabilityRequest {
  employeeId?: number | null
  fromDate: string
  toDate: string
  kind: string
  note?: string | null
}

export interface AvailabilityResult {
  block: AvailabilityRow
  regenerationRecommended: boolean
}

export interface AvailabilityPreview {
  employeeId: number
  fromDate: string
  toDate: string
  calendarDays: number
  weekdays: number
  months: string[]
  scheduledWorkingDays: number
  coverageAtRisk: number
  affectedBrandProcesses: string[]
  rosterExists: boolean
  publishedOverlap: boolean
  regenerationRecommended: boolean
  warnings: string[]
}

// -------------------------------------------------------------- accounts

export interface AccountRow {
  id: number
  email: string
  displayName: string
  role: Role
  podId?: number
  podName?: string
  employeeId?: number
  employeeName?: string
  enabled: boolean
  mustChangePassword: boolean
  lastLoginAt?: string
  createdAt?: string
}

export interface AccountRequest {
  email: string
  displayName: string
  role: Role
  podId?: number | null
  employeeId?: number | null
  password?: string | null
}

export interface AccountUpdateRequest {
  displayName: string
  role: Role
  podId?: number | null
  employeeId?: number | null
  enabled: boolean
}

export interface AccountResult {
  account: AccountRow
  temporaryPassword?: string
}
