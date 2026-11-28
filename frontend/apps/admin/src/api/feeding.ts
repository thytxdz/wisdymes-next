// 上料、下料、上料点库存、投料记录、投料拦截记录接口（2026-11-26）。上料点上的料和线边库记在同一套账里。
// 上料、下料带防重复提交的请求号（Idempotency-Key）：网络断了重试时用同一个，不会重复入账。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }

export type FeedingLoad = Nullable<
  Schemas['FeedingLoadView'],
  | 'equipmentCodes'
  | 'lineId'
  | 'lineName'
  | 'operationId'
  | 'operationCode'
  | 'warehouseCode'
  | 'materialCode'
  | 'materialName'
  | 'unit'
  | 'remainingQty'
  | 'consumedQty'
  | 'batchCode'
  | 'workOrderId'
  | 'remark'
  | 'unloadedBy'
  | 'unloadedAt'
>
export type FeedingBatch = Schemas['FeedingBatchRef']
export type FeedingEquipment = Nullable<Schemas['FeedingEquipmentRef'], 'name'>
export type FeedingAllowed = Nullable<
  Schemas['FeedingAllowedMaterial'],
  'materialId' | 'materialCode' | 'materialName' | 'groupId' | 'groupCode' | 'groupName'
>
export type FeedingWarehouse = Nullable<Schemas['FeedingWarehouseRef'], 'name'>
export type FeedingPoint = Omit<
  Nullable<
    Schemas['FeedingPointContext'],
    'lineId' | 'lineCode' | 'lineName' | 'operationId' | 'operationCode' | 'batch' | 'current'
  >,
  'equipment' | 'allowed' | 'warehouses' | 'current' | 'batch'
> & {
  equipment: FeedingEquipment[]
  allowed: FeedingAllowed[]
  warehouses: FeedingWarehouse[]
  current: FeedingLoad | null
  batch: FeedingBatch | null
}
export type LotCandidate = Nullable<
  Schemas['FeedingLotCandidate'],
  'materialCode' | 'materialName' | 'unit' | 'expiryDate'
>
export type CheckCode = Schemas['FeedingCheckResult']['code']
export type CheckLevel = Schemas['FeedingCheckResult']['level']
export type CheckResult = Schemas['FeedingCheckResult']
export interface LoadResult {
  load: FeedingLoad
  replaced: FeedingLoad | null
  warnings: CheckResult[]
}
export interface LoadInput {
  pointCode: string
  lotNo: string
  materialId?: string
  warehouseId?: string
  quantity?: number
  previousRemaining?: number
  remark?: string
}
export type LoadStatus = Schemas['FeedingLoadView']['status']
export interface LoadSearch {
  status?: LoadStatus
  keyword?: string
  lineId?: string
  from?: string
  to?: string
  page?: number
  size?: number
}
export interface LoadPage {
  items: FeedingLoad[]
  total: number
  page: number
  size: number
}
export type AdjustMode = Schemas['FeedingAdjustRequest']['mode']
export type Adjustment = Nullable<Schemas['FeedingAdjustmentView'], 'reasonLabel' | 'remark'>
export type CheckRecord = Nullable<
  Schemas['FeedCheckRecordView'],
  | 'pointCode'
  | 'equipmentCode'
  | 'lineId'
  | 'lineName'
  | 'operationId'
  | 'operationCode'
  | 'lotNo'
  | 'materialId'
  | 'materialCode'
  | 'materialName'
  | 'batchCode'
>
export interface CheckRecordSearch {
  level?: CheckLevel
  checkCode?: CheckCode
  keyword?: string
  from?: string
  to?: string
  page?: number
  size?: number
}
export interface CheckRecordPage {
  items: CheckRecord[]
  total: number
  page: number
  size: number
}
export type CheckSetting = Schemas['FeedCheckSetting']

const FEEDING = '/api/production/feeding'

function idempotent(requestId?: string) {
  return requestId ? { 'Idempotency-Key': requestId } : undefined
}

export const feedingApi = {
  point: (code: string) => request<FeedingPoint>('GET', `${FEEDING}/points/${encodeURIComponent(code)}`),
  equipmentPoints: (equipmentCode: string) =>
    request<FeedingPoint[]>('GET', `${FEEDING}/equipment-points`, { query: { equipmentCode } }),
  lots: (pointCode: string, lotNo: string) =>
    request<LotCandidate[]>('GET', `${FEEDING}/lots`, { query: { pointCode, lotNo } }),
  load: (body: LoadInput, requestId?: string) =>
    request<LoadResult>('POST', `${FEEDING}/load`, { body, headers: idempotent(requestId) }),
  unload: (loadId: string, remaining: number | undefined, remark: string | undefined, requestId?: string) =>
    request<FeedingLoad>('POST', `${FEEDING}/unload`, {
      body: { loadId, remaining, remark },
      headers: idempotent(requestId),
    }),
  loads: (query: LoadSearch) => request<LoadPage>('GET', `${FEEDING}/loads`, { query: { ...query } }),
  adjust: (loadId: string, body: { version: number; quantity: number; mode: AdjustMode; reasonCode: string; remark?: string }) =>
    request<FeedingLoad>('POST', `${FEEDING}/loads/${loadId}/adjust`, { body }),
  adjustments: (loadId: string) => request<Adjustment[]>('GET', `${FEEDING}/loads/${loadId}/adjustments`),
  checkRecords: (query: CheckRecordSearch) =>
    request<CheckRecordPage>('GET', `${FEEDING}/check-records`, { query: { ...query } }),
  checkSettings: () => request<CheckSetting[]>('GET', `${FEEDING}/check-settings`),
}

/**
 * 防重复提交的请求号：每次新的提交生成一个，网络失败重试时沿用。
 * 不用 crypto.randomUUID：PDA 用 http://局域网地址 打开时不是安全上下文，没有这个函数。
 */
export function newRequestId(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6]! & 0x0f) | 0x40
  bytes[8] = (bytes[8]! & 0x3f) | 0x80
  const hex = [...bytes].map((b) => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}
