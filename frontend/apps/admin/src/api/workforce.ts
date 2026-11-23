// 人员与班组接口（2026-11-22 决策）：
// - 班次全厂统一（跨零点的夜班算开始那天的生产日），整张表一起保存；
// - 班组 = 工序组合 + 固定班次，同一工序 + 班次（+ 产线）只能属于一个班组；
// - 人员和账号是一套，账号可选；上岗资质 = 工序 + 等级 + 有效期；
// - 轮班：人在班组之间轮换，只存轮换规则和手工调整，某人某天在哪个班组现算（手工调整 > 轮换规则 > 固定班组）。
import { request } from './http'
import type { DataStatus } from '@/components/status/dataStatus'

export interface Ref {
  id: string
  code: string
  name: string | null
  status: DataStatus
}

export interface OperationRef {
  id: string
  code: string
  names: Record<string, string>
  status: DataStatus
  areaId: string | null
  areaName: string | null
}

export interface EmployeeRef {
  id: string
  employeeNo: string
  name: string
}

// ---------- 班次 ----------

export interface BreakSpan {
  /** HH:mm 或 HH:mm:ss */
  startTime: string
  endTime: string
}

export interface ShiftView {
  id: string
  code: string
  name: string
  startTime: string
  endTime: string
  crossesMidnight: boolean
  minutes: number
  color: string | null
  sortOrder: number
  enabled: boolean
  breaks: BreakSpan[]
  teamCount: number
  remark: string | null
  version: number
}

export interface ShiftInput {
  id: string | null
  code: string
  name: string
  startTime: string
  endTime: string
  color: string | null
  enabled: boolean
  breaks: BreakSpan[]
  remark: string | null
  version: number | null
}

export interface CurrentShift {
  shiftId: string | null
  shiftCode: string | null
  shiftName: string | null
  productionDate: string
  now: string
}

// ---------- 班组 ----------

export interface TeamView {
  id: string
  code: string
  name: string | null
  shiftId: string | null
  shiftCode: string | null
  shiftName: string | null
  shiftColor: string | null
  operations: OperationRef[]
  /** 限定的产线，空 = 所有产线 */
  lines: Ref[]
  leaderId: string | null
  leaderNo: string | null
  leaderName: string | null
  /** 今天在这个班组的人数 */
  memberCount: number
  /** 今天的成员（取单条时才带） */
  members: EmployeeRef[]
  status: DataStatus
  missing: string[]
  remark: string | null
  ext: Record<string, unknown>
  version: number
  updatedBy: string
  updatedAt: string
}

export interface TeamBody {
  code: string
  name: string | null
  shiftId: string | null
  operationIds: string[]
  lineIds: string[]
  leaderId: string | null
  remark: string | null
  ext: Record<string, unknown>
}

export interface TeamFormOptions {
  shifts: ShiftView[]
  operations: OperationRef[]
  lines: Ref[]
  employees: EmployeeRef[]
}

// ---------- 人员 ----------

export type EmployeeStatus = 'ACTIVE' | 'LEFT'
export const EMPLOYEE_STATUSES: EmployeeStatus[] = ['ACTIVE', 'LEFT']
export type SkillState = 'VALID' | 'EXPIRING' | 'EXPIRED' | 'NOT_STARTED'
export type TeamSource = 'ADJUST' | 'ROTATION' | 'FIXED'
/** 资质等级：1 学员、2 合格、3 熟练、4 可带教 */
export const SKILL_LEVELS = [1, 2, 3, 4] as const
export const JOB_TITLE_DICT = 'masterdata.jobTitle'

export interface SkillView {
  operationId: string
  operationCode: string | null
  operationNames: Record<string, string>
  level: number
  validFrom: string | null
  validTo: string | null
  certificateNo: string | null
  remark: string | null
  state: SkillState
}

export interface SkillInput {
  operationId: string
  level: number
  validFrom: string | null
  validTo: string | null
  certificateNo: string | null
  remark: string | null
}

export interface EmployeeView {
  id: string
  employeeNo: string
  name: string
  badgeNo: string | null
  departmentId: string | null
  departmentName: string | null
  jobTitle: string | null
  phone: string | null
  hireDate: string | null
  status: EmployeeStatus
  /** 固定班组（不轮班的人） */
  teamId: string | null
  teamName: string | null
  /** 今天在哪个班组 */
  todayTeamId: string | null
  todayTeamName: string | null
  todaySource: TeamSource | null
  rotationGroupId: string | null
  rotationGroupName: string | null
  userId: string | null
  username: string | null
  skills: SkillView[]
  expiredSkills: number
  expiringSkills: number
  remark: string | null
  ext: Record<string, unknown>
  version: number
  updatedBy: string
  updatedAt: string
}

export interface EmployeeBody {
  employeeNo: string
  name: string
  badgeNo: string | null
  departmentId: string | null
  jobTitle: string | null
  phone: string | null
  hireDate: string | null
  status: EmployeeStatus
  teamId: string | null
  userId: string | null
  skills: SkillInput[]
  remark: string | null
  ext: Record<string, unknown>
}

export interface EmployeeFormOptions {
  departments: Ref[]
  teams: Ref[]
  users: Ref[]
  operations: OperationRef[]
  rotationGroups: Ref[]
}

export type BatchField = 'DEPARTMENT' | 'JOB_TITLE' | 'TEAM' | 'STATUS' | 'ROTATION_GROUP'

export interface ImportEmployeeRow {
  employeeNo: string
  name: string
  badgeNo: string
  department: string
  jobTitle: string
  phone: string
  hireDate: string
  team: string
  username: string
  remark: string
}

export interface ImportResult {
  created: number
  updated: number
  errors: string[]
}

export interface SkillRule {
  operationId: string
  operationCode: string | null
  operationNames: Record<string, string>
  minLevel: number
  remindDays: number
}

// ---------- 轮班 ----------

export type CycleUnit = 'DAY' | 'WEEK'

export interface RotationStep {
  /** 空 = 休息 */
  teamId: string | null
  teamCode: string | null
  teamName: string | null
  shiftColor: string | null
}

export interface RotationGroupView {
  id: string
  code: string
  name: string
  cycleUnit: CycleUnit
  startDate: string
  steps: RotationStep[]
  members: EmployeeRef[]
  remark: string | null
  version: number
}

export interface RotationGroupBody {
  code: string
  name: string
  cycleUnit: CycleUnit
  startDate: string
  /** 每一步的班组，null = 休息 */
  steps: (string | null)[]
  memberIds: string[]
  remark: string | null
}

export interface RosterCell {
  teamId: string | null
  source: TeamSource | null
  remark: string | null
}

export interface RosterRow {
  employeeId: string
  employeeNo: string
  name: string
  rotationGroupId: string | null
  rotationGroupName: string | null
  fixedTeamId: string | null
  cells: RosterCell[]
}

export interface TeamChip {
  id: string
  code: string
  name: string | null
  shiftId: string | null
  shiftName: string | null
  shiftColor: string | null
}

export interface Roster {
  days: string[]
  rows: RosterRow[]
  /** 班组（带班次颜色），停用的不列 */
  teams: TeamChip[]
}

export interface AdjustInput {
  employeeId: string
  date: string
  teamId: string | null
  restore?: boolean
  remark?: string | null
}

export const shiftApi = {
  list: () => request<ShiftView[]>('GET', '/api/masterdata/shifts'),
  current: () => request<CurrentShift>('GET', '/api/masterdata/shifts/current'),
  save: (shifts: ShiftInput[]) => request<ShiftView[]>('PUT', '/api/masterdata/shifts', { body: { shifts } }),
}

const TEAMS = '/api/masterdata/teams'

export const teamApi = {
  list: () => request<TeamView[]>('GET', TEAMS),
  get: (id: string) => request<TeamView>('GET', `${TEAMS}/${id}`),
  formOptions: () => request<TeamFormOptions>('GET', `${TEAMS}/form-options`),
  create: (body: TeamBody & { activate: boolean }) => request<TeamView>('POST', TEAMS, { body }),
  update: (id: string, body: TeamBody & { version: number }) => request<TeamView>('PUT', `${TEAMS}/${id}`, { body }),
  generate: (body: {
    codePrefix: string
    namePrefix: string
    shiftIds: string[]
    operationIds: string[]
    lineIds: string[]
    activate: boolean
  }) => request<TeamView[]>('POST', `${TEAMS}/generate`, { body }),
  remove: (id: string) => request<void>('DELETE', `${TEAMS}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${TEAMS}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${TEAMS}/deactivate`, { body: { ids } }),
}

const EMPLOYEES = '/api/masterdata/employees'

export const employeeApi = {
  list: () => request<EmployeeView[]>('GET', EMPLOYEES),
  get: (id: string) => request<EmployeeView>('GET', `${EMPLOYEES}/${id}`),
  formOptions: () => request<EmployeeFormOptions>('GET', `${EMPLOYEES}/form-options`),
  create: (body: EmployeeBody) => request<EmployeeView>('POST', EMPLOYEES, { body }),
  update: (id: string, body: EmployeeBody & { version: number }) =>
    request<EmployeeView>('PUT', `${EMPLOYEES}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${EMPLOYEES}/${id}`),
  batchUpdate: (body: {
    ids: string[]
    fields: BatchField[]
    departmentId?: string | null
    jobTitle?: string | null
    teamId?: string | null
    status?: EmployeeStatus | null
    rotationGroupId?: string | null
  }) => request<void>('POST', `${EMPLOYEES}/batch-update`, { body }),
  addSkills: (employeeIds: string[], skill: SkillInput) =>
    request<void>('POST', `${EMPLOYEES}/skills`, { body: { employeeIds, skill } }),
  importRows: (rows: ImportEmployeeRow[]) => request<ImportResult>('POST', `${EMPLOYEES}/import`, { body: { rows } }),
  skillRules: () => request<SkillRule[]>('GET', `${EMPLOYEES}/skill-rules`),
  saveSkillRules: (rules: { operationId: string; minLevel: number; remindDays: number }[]) =>
    request<SkillRule[]>('PUT', `${EMPLOYEES}/skill-rules`, { body: { rules } }),
}

const ROSTER = '/api/masterdata/roster'

export const rosterApi = {
  get: (from: string, to: string) => request<Roster>('GET', `${ROSTER}?from=${from}&to=${to}`),
  saveAdjustments: (items: AdjustInput[]) => request<void>('PUT', `${ROSTER}/adjustments`, { body: { items } }),
  importAdjustments: (rows: { employeeNo: string; date: string; team: string }[]) =>
    request<ImportResult>('POST', `${ROSTER}/adjustments/import`, { body: { rows } }),
  groups: () => request<RotationGroupView[]>('GET', `${ROSTER}/groups`),
  createGroup: (body: RotationGroupBody) => request<RotationGroupView>('POST', `${ROSTER}/groups`, { body }),
  updateGroup: (id: string, body: RotationGroupBody & { version: number }) =>
    request<RotationGroupView>('PUT', `${ROSTER}/groups/${id}`, { body }),
  removeGroup: (id: string) => request<void>('DELETE', `${ROSTER}/groups/${id}`),
}

/** "08:00:00" → "08:00" */
export const hhmm = (time: string | null | undefined) => (time ? time.slice(0, 5) : '')
