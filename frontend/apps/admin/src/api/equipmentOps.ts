// 设备运维接口（2026-11-26）：工装台账与装机、工装位置、点检 / 保养 / 校验计划和任务、维修工单、资产履历。
// 类型来自后端生成的 schema.d.ts；可能为空的字段这里改正。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }

export interface Page<T> {
  items: T[]
  total: number
  page: number
  size: number
}

export type AssetType = Schemas['AssetEventView']['assetType']

// ---------- 工装 ----------

export type ToolingState = Schemas['ToolingView']['state']
export type RemovedTo = Schemas['ToolingRemoveRequest']['to']
export type ToolingMounted = Schemas['ToolingMounted']
export type Tooling = Nullable<
  Omit<Schemas['ToolingView'], 'mounted'> & { mounted: ToolingMounted | null },
  'materialName' | 'serialNo' | 'responsible' | 'receivedDate' | 'remark'
>
export type SaveTooling = Schemas['SaveTooling']
export type ToolingTypeOption = Nullable<Schemas['ToolingTypeOption'], 'name' | 'spec'>
export type ToolingEquipmentOption = Nullable<Schemas['ToolingEquipmentOption'], 'name' | 'modelId' | 'modelCode'>
export type ToolingModelOption = Nullable<Schemas['ToolingModelOption'], 'name'>
export type ToolingPosition = Nullable<Schemas['ToolingPositionView'], 'remark'>
export type PositionRow = Schemas['ToolingPositionRow']
export type ToolingSlot = Nullable<
  Schemas['ToolingSlotView'],
  'toolingId' | 'toolingCode' | 'toolingName' | 'installationId' | 'installedAt'
>
export type ToolingInstallation = Nullable<
  Schemas['ToolingInstallationView'],
  'removedBy' | 'removedAt' | 'removedTo' | 'removeReason'
>
export interface ToolingSearch {
  keyword?: string
  state?: ToolingState
  materialId?: string
  equipmentId?: string
  page?: number
  size?: number
}

const TOOLING = '/api/equipment/tooling'
const POSITIONS = '/api/equipment/tooling-positions'

export const toolingApi = {
  search: (query: ToolingSearch) => request<Page<Tooling>>('GET', TOOLING, { query: { ...query } }),
  get: (id: string) => request<Tooling>('GET', `${TOOLING}/${id}`),
  types: (keyword?: string) => request<ToolingTypeOption[]>('GET', `${TOOLING}/types`, { query: { keyword } }),
  equipment: (keyword?: string) =>
    request<ToolingEquipmentOption[]>('GET', `${TOOLING}/equipment-options`, { query: { keyword } }),
  create: (body: SaveTooling) => request<Tooling>('POST', TOOLING, { body }),
  update: (id: string, body: SaveTooling) => request<Tooling>('PUT', `${TOOLING}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${TOOLING}/${id}`),
  scrap: (id: string, version: number, reason?: string) =>
    request<Tooling>('POST', `${TOOLING}/${id}/scrap`, { body: { version, reason } }),
  slots: (equipmentId: string) => request<ToolingSlot[]>('GET', `${TOOLING}/slots`, { query: { equipmentId } }),
  installations: (query: { toolingId?: string; equipmentId?: string }) =>
    request<ToolingInstallation[]>('GET', `${TOOLING}/installations`, { query: { ...query } }),
  install: (id: string, equipmentId: string, positionId: string, version: number) =>
    request<Tooling>('POST', `${TOOLING}/${id}/install`, { body: { equipmentId, positionId, version } }),
  unmount: (id: string, to: RemovedTo, version: number, reason?: string) =>
    request<Tooling>('POST', `${TOOLING}/${id}/remove`, { body: { to, version, reason } }),
  replace: (body: { equipmentId: string; positionId: string; newToolingId: string; to: RemovedTo; reason?: string }) =>
    request<ToolingSlot[]>('POST', `${TOOLING}/replace`, { body }),
}

export const toolingPositionApi = {
  models: (keyword?: string) => request<ToolingModelOption[]>('GET', `${POSITIONS}/models`, { query: { keyword } }),
  list: (modelId: string) => request<ToolingPosition[]>('GET', POSITIONS, { query: { modelId } }),
  save: (modelId: string, rows: PositionRow[]) =>
    request<ToolingPosition[]>('PUT', POSITIONS, { body: { modelId, rows } }),
}

// ---------- 点检、保养、校验 ----------

export type CareKind = Schemas['CarePlanView']['kind']
export type TriggerType = Schemas['CarePlanView']['triggerType']
export type ValueType = Schemas['CarePlanItemView']['valueType']
export type DataStatus = Schemas['CarePlanView']['status']
export type CarePlan = Nullable<
  Schemas['CarePlanView'],
  'name' | 'targetClassId' | 'targetClassCode' | 'targetClassName' | 'level' | 'levelLabel' | 'cycleDays' | 'startDate' | 'remark'
>
export type CarePlanItem = Nullable<
  Schemas['CarePlanItemView'],
  'method' | 'standard' | 'unit' | 'lowerLimit' | 'upperLimit'
>
export type CarePlanOverride = Nullable<Schemas['CarePlanOverrideView'], 'cycleDays'>
export type CareSchedule = Nullable<Schemas['CareScheduleView'], 'lastDoneAt'>
export interface CarePlanDetail {
  plan: CarePlan
  items: CarePlanItem[]
  overrides: CarePlanOverride[]
  schedules: CareSchedule[]
}
export type SavePlan = Schemas['CareSavePlan']
export type PlanItemInput = Schemas['CarePlanItemInput']
export type TargetClassOption = Nullable<Schemas['CareTargetClassOption'], 'name'>
export type CareAssetOption = Nullable<Schemas['CareAssetOption'], 'name'>
export interface PlanSearch {
  kind?: CareKind
  status?: DataStatus
  targetType?: AssetType
  keyword?: string
  page?: number
  size?: number
}

export type TaskStatus = Schemas['CareTaskView']['status']
export type Judgement = NonNullable<Schemas['CareTaskView']['result']>
export type CareTask = Nullable<
  Schemas['CareTaskView'],
  | 'assetName'
  | 'productionDate'
  | 'shiftCode'
  | 'result'
  | 'planNames'
  | 'remark'
  | 'executedBy'
  | 'executedAt'
  | 'confirmedBy'
  | 'confirmedAt'
  | 'confirmRemark'
  | 'cancelReason'
  | 'repairOrderId'
  | 'repairOrderCode'
>
export type CareTaskPlan = Nullable<Schemas['CareTaskPlanView'], 'planName' | 'level' | 'levelLabel'>
export type CareTaskLine = Nullable<
  Schemas['CareTaskLineView'],
  'method' | 'standard' | 'unit' | 'lowerLimit' | 'upperLimit' | 'valueNumber' | 'valueCheck' | 'judgement' | 'remark'
>
export interface CareTaskDetail {
  task: CareTask
  plans: CareTaskPlan[]
  lines: CareTaskLine[]
}
export type ExecuteLine = Schemas['CareExecuteLine']
export interface TaskSearch {
  kind?: CareKind
  status?: TaskStatus
  assetType?: AssetType
  keyword?: string
  overdue?: boolean
  page?: number
  size?: number
}

const PLANS = '/api/equipment/care-plans'
const TASKS = '/api/equipment/care-tasks'

export const carePlanApi = {
  search: (query: PlanSearch) => request<Page<CarePlan>>('GET', PLANS, { query: { ...query } }),
  get: (id: string) => request<CarePlanDetail>('GET', `${PLANS}/${id}`),
  classes: (type: AssetType, keyword?: string) =>
    request<TargetClassOption[]>('GET', `${PLANS}/target-classes`, { query: { type, keyword } }),
  assets: (type: AssetType, classId: string) =>
    request<CareAssetOption[]>('GET', `${PLANS}/assets`, { query: { type, classId } }),
  create: (body: SavePlan) => request<CarePlanDetail>('POST', PLANS, { body }),
  update: (id: string, body: SavePlan) => request<CarePlanDetail>('PUT', `${PLANS}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${PLANS}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${PLANS}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${PLANS}/deactivate`, { body: { ids } }),
}

export const careTaskApi = {
  search: (query: TaskSearch) => request<Page<CareTask>>('GET', TASKS, { query: { ...query } }),
  get: (id: string) => request<CareTaskDetail>('GET', `${TASKS}/${id}`),
  generate: () => request<{ created: number; merged: number }>('POST', `${TASKS}/generate`),
  execute: (id: string, body: { version: number; lines: ExecuteLine[]; remark?: string; reportRepair?: boolean }) =>
    request<CareTaskDetail>('POST', `${TASKS}/${id}/execute`, { body }),
  confirm: (id: string, version: number, approved: boolean, note?: string) =>
    request<CareTaskDetail>('POST', `${TASKS}/${id}/confirm`, { body: { version, approved, note } }),
  cancel: (id: string, version: number, reason: string) =>
    request<CareTaskDetail>('POST', `${TASKS}/${id}/cancel`, { body: { version, reason } }),
  repair: (id: string, version: number, title?: string) =>
    request<CareTaskDetail>('POST', `${TASKS}/${id}/repair`, { body: { version, title } }),
}

// ---------- 维修工单 ----------

export type RepairStatus = Schemas['RepairView']['status']
export type Urgency = Schemas['RepairView']['urgency']
export type RepairOrder = Nullable<
  Schemas['RepairView'],
  | 'assetName'
  | 'description'
  | 'sourceTaskId'
  | 'acceptedBy'
  | 'acceptedAt'
  | 'repairStartedAt'
  | 'repairFinishedAt'
  | 'causeCode'
  | 'causeLabel'
  | 'cause'
  | 'solution'
  | 'vendor'
  | 'outsourcedAt'
  | 'expectedReturn'
  | 'returnedAt'
  | 'confirmedBy'
  | 'confirmedAt'
  | 'cancelReason'
  | 'responseMinutes'
  | 'repairMinutes'
>
export type RepairLog = Nullable<Schemas['RepairLogView'], 'fromStatus' | 'note'>
export interface RepairDetail {
  order: RepairOrder
  logs: RepairLog[]
}
export type RepairAssetOption = Nullable<Schemas['RepairAssetOption'], 'name'>
export type ReportRequest = Schemas['ReportRequest']
export interface RepairSearch {
  status?: RepairStatus
  assetType?: AssetType
  keyword?: string
  open?: boolean
  page?: number
  size?: number
}

const REPAIRS = '/api/equipment/repairs'

export const repairApi = {
  search: (query: RepairSearch) => request<Page<RepairOrder>>('GET', REPAIRS, { query: { ...query } }),
  get: (id: string) => request<RepairDetail>('GET', `${REPAIRS}/${id}`),
  assets: (type?: AssetType, keyword?: string) =>
    request<RepairAssetOption[]>('GET', `${REPAIRS}/assets`, { query: { type, keyword } }),
  report: (body: ReportRequest) => request<RepairDetail>('POST', REPAIRS, { body }),
  accept: (id: string, version: number) => request<RepairDetail>('POST', `${REPAIRS}/${id}/accept`, { body: { version } }),
  outsource: (id: string, body: { version: number; vendor: string; expectedReturn?: string; note?: string }) =>
    request<RepairDetail>('POST', `${REPAIRS}/${id}/outsource`, { body }),
  returnBack: (id: string, version: number, note?: string) =>
    request<RepairDetail>('POST', `${REPAIRS}/${id}/return`, { body: { version, note } }),
  finish: (id: string, body: { version: number; causeCode: string; cause?: string; solution: string }) =>
    request<RepairDetail>('POST', `${REPAIRS}/${id}/finish`, { body }),
  confirm: (id: string, version: number, approved: boolean, note?: string) =>
    request<RepairDetail>('POST', `${REPAIRS}/${id}/confirm`, { body: { version, approved, note } }),
  cancel: (id: string, version: number, reason: string) =>
    request<RepairDetail>('POST', `${REPAIRS}/${id}/cancel`, { body: { version, reason } }),
}

// ---------- 资产履历 ----------

export type AssetEventType = Schemas['AssetEventView']['eventType']
export type AssetEvent = Nullable<Schemas['AssetEventView'], 'refType' | 'refId' | 'refCode' | 'summary'>
export interface AssetEventSearch {
  assetType?: AssetType
  assetId?: string
  assetCode?: string
  eventType?: AssetEventType
  page?: number
  size?: number
}

export const assetEventApi = {
  search: (query: AssetEventSearch) =>
    request<Page<AssetEvent>>('GET', '/api/equipment/asset-events', { query: { ...query } }),
}
