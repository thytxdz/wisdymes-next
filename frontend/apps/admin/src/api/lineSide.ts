// 物料与线边接口（2026-11-26）：线边库、线边物料单（领料、补料、退料、收料确认）、线边库存。
// 库存记在库存核心（一套账），页面在生产管理。类型来自后端生成的 schema.d.ts；可能为空的字段这里改正。
import type { components } from './schema'
import { request } from './http'
import type { ImportResult } from './workforce'

type Schemas = components['schemas']
type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }

export type LineWarehouse = Nullable<Schemas['WarehouseView'], 'name' | 'remark'>
export type LineWarehouseOptions = Schemas['LineWarehouseOptions']
export type SaveLineWarehouse = Schemas['SaveLineWarehouse']

export type RequestType = Schemas['MaterialRequestView']['type']
export type RequestStatus = Schemas['MaterialRequestView']['status']
export type MaterialRequest = Nullable<
  Schemas['MaterialRequestView'],
  | 'warehouseName'
  | 'workOrderId'
  | 'workOrderCode'
  | 'reasonCode'
  | 'reasonLabel'
  | 'remark'
  | 'submittedBy'
  | 'submittedAt'
  | 'closedBy'
  | 'closedAt'
>
export type MaterialRequestLine = Nullable<
  Schemas['MaterialRequestLineView'],
  'materialName' | 'planQty' | 'lotId' | 'lotNo'
>
export type MaterialReceipt = Schemas['MaterialReceiptView']
export interface MaterialRequestDetail {
  request: MaterialRequest
  lines: MaterialRequestLine[]
  receipts: MaterialReceipt[]
}
export interface RequestSearch {
  type?: RequestType
  status?: RequestStatus
  warehouseId?: string
  keyword?: string
  page?: number
  size?: number
}
export interface RequestPage {
  items: MaterialRequest[]
  total: number
  page: number
  size: number
}
export type PlanLine = Nullable<Schemas['PlanLine'], 'materialName'>
export type WorkOrderOption = Nullable<Schemas['WorkOrderOption'], 'materialCode' | 'materialName'>
export type WarehouseOption = Nullable<Schemas['WarehouseOption'], 'name'>
export type SaveRequest = Schemas['SaveRequest']
export type RequestLineInput = Schemas['RequestLineInput']
export type ReceiveEntry = Schemas['ReceiveEntry']

export type StockRow = Nullable<
  Schemas['StockRow'],
  'warehouseName' | 'materialCode' | 'materialName' | 'unit' | 'supplierLot' | 'mfgDate' | 'expiryDate'
>
export interface StockPage {
  items: StockRow[]
  total: number
  page: number
  size: number
}
export interface StockSearch {
  warehouseId?: string
  keyword?: string
  includeZero?: boolean
  page?: number
  size?: number
}
export type StockMovement = Nullable<
  Schemas['StockMovementRow'],
  'refDocType' | 'refDocCode' | 'reasonCode' | 'remark'
>
export type StockImportRow = Schemas['StockImportRow']

const WAREHOUSES = '/api/production/line-warehouses'
const REQUESTS = '/api/production/material-requests'
const STOCK = '/api/production/line-stock'

export const lineWarehouseApi = {
  list: () => request<LineWarehouse[]>('GET', WAREHOUSES),
  options: () => request<LineWarehouseOptions>('GET', `${WAREHOUSES}/options`),
  create: (body: SaveLineWarehouse) => request<LineWarehouse>('POST', WAREHOUSES, { body }),
  update: (id: string, body: SaveLineWarehouse) => request<LineWarehouse>('PUT', `${WAREHOUSES}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${WAREHOUSES}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${WAREHOUSES}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${WAREHOUSES}/deactivate`, { body: { ids } }),
}

export const materialRequestApi = {
  search: (query: RequestSearch) => request<RequestPage>('GET', REQUESTS, { query: { ...query } }),
  get: (id: string) => request<MaterialRequestDetail>('GET', `${REQUESTS}/${id}`),
  warehouses: () => request<WarehouseOption[]>('GET', `${REQUESTS}/warehouses`),
  workOrders: (keyword?: string, warehouseId?: string) =>
    request<WorkOrderOption[]>('GET', `${REQUESTS}/work-orders`, { query: { keyword, warehouseId } }),
  plan: (workOrderId: string, warehouseId: string, requestId?: string) =>
    request<PlanLine[]>('GET', `${REQUESTS}/plan`, { query: { workOrderId, warehouseId, requestId } }),
  returnCandidates: (warehouseId: string, keyword?: string) =>
    request<StockPage>('GET', `${REQUESTS}/return-candidates`, { query: { warehouseId, keyword, size: 200 } }),
  create: (body: SaveRequest) => request<MaterialRequestDetail>('POST', REQUESTS, { body }),
  update: (id: string, body: SaveRequest) => request<MaterialRequestDetail>('PUT', `${REQUESTS}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${REQUESTS}/${id}`),
  submit: (id: string, version: number) =>
    request<MaterialRequestDetail>('POST', `${REQUESTS}/${id}/submit`, { body: { version } }),
  /** requestId：防重复提交的请求号（网络断了重试时用同一个），可以不传 */
  receive: (id: string, version: number, entries: ReceiveEntry[], requestId?: string) =>
    request<MaterialRequestDetail>('POST', `${REQUESTS}/${id}/receive`, {
      body: { version, entries },
      headers: requestId ? { 'Idempotency-Key': requestId } : undefined,
    }),
  close: (id: string, version: number) =>
    request<MaterialRequestDetail>('POST', `${REQUESTS}/${id}/close`, { body: { version } }),
}

export const lineStockApi = {
  search: (query: StockSearch) => request<StockPage>('GET', STOCK, { query: { ...query } }),
  warehouses: () => request<WarehouseOption[]>('GET', `${STOCK}/warehouses`),
  movements: (lotId: string, warehouseId?: string) =>
    request<StockMovement[]>('GET', `${STOCK}/movements`, { query: { lotId, warehouseId } }),
  importRows: (rows: StockImportRow[]) => request<ImportResult>('POST', `${STOCK}/import`, { body: { rows } }),
}
