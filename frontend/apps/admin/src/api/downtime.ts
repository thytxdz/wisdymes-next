// 设备运行状态与停机接口（2026-11-29）：设备状态看板、停机记录、统计、停机原因。
// 类型来自后端生成的 schema.d.ts；可能为空的字段这里改正。
import type { components } from './schema'
import { request } from './http'
import type { Page } from './equipmentOps'

type Schemas = components['schemas']
type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }

export type RunState = Schemas['EquipmentRunState']['state']
export type DowntimeCategory = Schemas['DowntimeReason']['category']
export type DowntimeSource = Schemas['Downtime']['source']

export type DowntimeReason = Nullable<Schemas['DowntimeReason'], 'name'>
export type DowntimeReasonSave = Schemas['DowntimeReasonSave']
export type Downtime = Nullable<
  Schemas['Downtime'],
  | 'equipmentName'
  | 'lineId'
  | 'endAt'
  | 'shiftId'
  | 'deviceState'
  | 'alarmCode'
  | 'reasonId'
  | 'reasonName'
  | 'category'
  | 'classifiedBy'
  | 'classifiedAt'
  | 'remark'
  | 'repairOrderId'
  | 'repairOrderCode'
>
export type RunStateView = Nullable<
  Schemas['EquipmentRunState'],
  'equipmentName' | 'lineCode' | 'lineName' | 'alarmCode' | 'openDowntimeId'
>
export type StateSegment = Nullable<Schemas['EquipmentStateSegment'], 'endAt' | 'alarmCode'>
export type DowntimeStatsRow = Nullable<
  Schemas['DowntimeStatsRow'],
  'equipmentName' | 'availability' | 'mtbfMinutes' | 'mttrMinutes'
>
export type DowntimeEquipmentOption = Nullable<Schemas['DowntimeEquipmentOption'], 'name'>
export type ManualDowntime = Schemas['DowntimeManual']

export interface DowntimeSearch {
  equipmentId?: string
  lineId?: string
  category?: DowntimeCategory
  reasonId?: string
  pending?: boolean
  open?: boolean
  source?: DowntimeSource
  from?: string
  to?: string
  keyword?: string
  page?: number
  size?: number
}

const DOWNTIMES = '/api/equipment/downtimes'
const REASONS = '/api/equipment/downtime-reasons'
const STATES = '/api/equipment/run-states'

export const downtimeApi = {
  search: (query: DowntimeSearch) => request<Page<Downtime>>('GET', DOWNTIMES, { query: { ...query } }),
  get: (id: string) => request<Downtime>('GET', `${DOWNTIMES}/${id}`),
  equipment: (keyword?: string) =>
    request<DowntimeEquipmentOption[]>('GET', `${DOWNTIMES}/equipment-options`, { query: { keyword } }),
  classify: (ids: string[], reasonId: string, remark?: string) =>
    request<Downtime[]>('POST', `${DOWNTIMES}/classify`, { body: { ids, reasonId, remark } }),
  toRepair: (id: string, title: string, description?: string) =>
    request<Downtime>('POST', `${DOWNTIMES}/${id}/repair`, { body: { title, description } }),
  create: (body: ManualDowntime) => request<Downtime>('POST', DOWNTIMES, { body }),
  update: (id: string, body: ManualDowntime) => request<Downtime>('PUT', `${DOWNTIMES}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${DOWNTIMES}/${id}`),
  stats: (from: string, to: string, lineId?: string) =>
    request<DowntimeStatsRow[]>('GET', `${DOWNTIMES}/stats`, { query: { from, to, lineId } }),
}

export const downtimeReasonApi = {
  list: (activeOnly?: boolean) => request<DowntimeReason[]>('GET', REASONS, { query: { activeOnly } }),
  create: (body: DowntimeReasonSave) => request<DowntimeReason>('POST', REASONS, { body }),
  update: (id: string, body: DowntimeReasonSave) => request<DowntimeReason>('PUT', `${REASONS}/${id}`, { body }),
  activate: (id: string) => request<DowntimeReason>('POST', `${REASONS}/${id}/activate`),
  deactivate: (id: string) => request<DowntimeReason>('POST', `${REASONS}/${id}/deactivate`),
}

export const runStateApi = {
  list: (lineId?: string, keyword?: string) =>
    request<RunStateView[]>('GET', STATES, { query: { lineId, keyword } }),
  timeline: (equipmentId: string, day: string) =>
    request<StateSegment[]>('GET', `${STATES}/${equipmentId}/timeline`, { query: { day } }),
}
