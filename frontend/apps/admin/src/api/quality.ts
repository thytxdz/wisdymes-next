// 质量管理接口（2026-11-26，第 1 批）：冻结单、不良品处置。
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

// ---------- 冻结单 ----------

export type HoldStatus = Schemas['HoldView']['status']
export type HoldTargetType = Schemas['HoldItemView']['targetType']
export type HoldItemStatus = Schemas['HoldItemView']['status']
export type Hold = Nullable<
  Schemas['HoldView'],
  'description' | 'blockOperationId' | 'blockOperationCode' | 'scopeNote' | 'closedAt'
>
export type HoldItem = Nullable<
  Schemas['HoldItemView'],
  | 'materialId'
  | 'materialCode'
  | 'materialName'
  | 'currentState'
  | 'operationCode'
  | 'batchCode'
  | 'releasedBy'
  | 'releasedAt'
  | 'releaseRemark'
  | 'dispositionId'
  | 'dispositionCode'
>
export interface HoldDetail {
  hold: Hold
  items: HoldItem[]
}
export interface HoldSearch {
  status?: HoldStatus
  keyword?: string
  page?: number
  size?: number
}
export type CreateHold = Schemas['HoldCreateRequest']
export type QualityOperationOption = Schemas['QualityOperationOption']
export type QualityBatchOption = Nullable<Schemas['QualityBatchOption'], 'productCode' | 'productName'>
export type QualityLotOption = Nullable<Schemas['QualityLotOption'], 'materialCode' | 'materialName' | 'unit'>
export type QualityEquipmentOption = Nullable<Schemas['QualityEquipmentOption'], 'name'>

const HOLDS = '/api/quality/holds'

export const holdApi = {
  search: (query: HoldSearch) => request<Page<Hold>>('GET', HOLDS, { query: { ...query } }),
  get: (id: string) => request<HoldDetail>('GET', `${HOLDS}/${id}`),
  create: (body: CreateHold) => request<HoldDetail>('POST', HOLDS, { body }),
  release: (id: string, itemIds: string[], remark: string) =>
    request<HoldDetail>('POST', `${HOLDS}/${id}/release`, { body: { itemIds, remark } }),
  operations: () => request<QualityOperationOption[]>('GET', `${HOLDS}/operations`),
  batches: (keyword?: string) => request<QualityBatchOption[]>('GET', `${HOLDS}/batches`, { query: { keyword } }),
  lots: (lotNo: string) => request<QualityLotOption[]>('GET', `${HOLDS}/lots`, { query: { lotNo } }),
  equipment: (keyword?: string) =>
    request<QualityEquipmentOption[]>('GET', `${HOLDS}/equipment`, { query: { keyword } }),
}

// ---------- 不良品处置 ----------

export type DispositionTargetType = Schemas['DispositionView']['targetType']
export type DispositionAction = Schemas['DispositionView']['action']
export type Disposition = Nullable<
  Schemas['DispositionView'],
  'reasonCode' | 'reasonLabel' | 'remark' | 'holdId' | 'holdCode'
>
export type DispositionItem = Nullable<
  Schemas['DispositionItemView'],
  | 'materialCode'
  | 'materialName'
  | 'batchCode'
  | 'operationCode'
  | 'stateBefore'
  | 'stateAfter'
  | 'ngCode'
  | 'targetOperationCode'
  | 'scrapQty'
>
export interface DispositionDetail {
  disposition: Disposition
  items: DispositionItem[]
}
export interface DispositionSearch {
  targetType?: DispositionTargetType
  action?: DispositionAction
  keyword?: string
  page?: number
  size?: number
}
export interface UnitSearch {
  operationId?: string
  batchId?: string
  keyword?: string
  page?: number
  size?: number
}
export type DispositionUnit = Nullable<
  Schemas['DispositionUnit'],
  'materialCode' | 'materialName' | 'batchCode' | 'operationCode' | 'lastResult' | 'ngCode' | 'lastTime'
>
export type ReworkTarget = Nullable<Schemas['DispositionReworkTarget'], 'maxRefeeds'>
export type CreateDisposition = Schemas['DispositionCreateRequest']

const DISPOSITIONS = '/api/quality/dispositions'

export const dispositionApi = {
  search: (query: DispositionSearch) =>
    request<Page<Disposition>>('GET', DISPOSITIONS, { query: { ...query } }),
  get: (id: string) => request<DispositionDetail>('GET', `${DISPOSITIONS}/${id}`),
  create: (body: CreateDisposition) => request<DispositionDetail>('POST', DISPOSITIONS, { body }),
  pendingUnits: (query: UnitSearch) =>
    request<Page<DispositionUnit>>('GET', `${DISPOSITIONS}/pending-units`, { query: { ...query } }),
  pendingLots: () => request<HoldItem[]>('GET', `${DISPOSITIONS}/pending-lots`),
  units: (codes: string[]) =>
    request<DispositionUnit[]>('GET', `${DISPOSITIONS}/units`, { query: { codes: codes.join(',') } }),
  reworkTargets: (code: string) =>
    request<ReworkTarget[]>('GET', `${DISPOSITIONS}/rework-targets`, { query: { code } }),
}
