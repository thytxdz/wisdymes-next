// 领料收料（2026-11-26）：线边收料确认，和管理端同一个接口；确认收料带防重复提交的请求号。
import type { components } from '@admin-api/schema'
import { request } from './http'

type Schemas = components['schemas']

export type WarehouseOption = Schemas['WarehouseOption']
export type MaterialRequest = Schemas['MaterialRequestView']
export type MaterialRequestLine = Schemas['MaterialRequestLineView']
export interface MaterialRequestDetail {
  request: MaterialRequest
  lines: MaterialRequestLine[]
}
export interface ReceiveEntry {
  lineId: string
  lotNo: string
  quantity: number
}
interface Page<T> {
  items: T[]
  total: number
}

const REQUESTS = '/api/production/material-requests'

export const receiveApi = {
  warehouses: () => request<WarehouseOption[]>('GET', `${REQUESTS}/warehouses`),
  /** 已提交、等收料的领料单和补料单 */
  pending: async (warehouseId: string) => {
    const [picks, supplements] = await Promise.all(
      (['PICK', 'SUPPLEMENT'] as const).map((type) =>
        request<Page<MaterialRequest>>('GET', REQUESTS, {
          query: { type, status: 'SUBMITTED', warehouseId, size: 100 },
        }),
      ),
    )
    return [...picks!.items, ...supplements!.items]
  },
  get: (id: string) => request<MaterialRequestDetail>('GET', `${REQUESTS}/${id}`),
  receive: (id: string, version: number, entries: ReceiveEntry[], requestId: string) =>
    request<MaterialRequestDetail>('POST', `${REQUESTS}/${id}/receive`, {
      body: { version, entries },
      headers: { 'Idempotency-Key': requestId },
    }),
}
