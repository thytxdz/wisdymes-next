// 生产管理接口（2026-11-25）：设备激活批次。以后还有上料、线边库存、报工报料、返工。
// 类型全部来自后端生成的 schema.d.ts；可能为空的字段这里改正。
import type { components, paths } from './schema'
import { request } from './http'

type Schemas = components['schemas']
type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }

export type ActivationLine = Nullable<Schemas['ActivationLine'], 'code' | 'name'>
export type ActivationOperation = Nullable<Schemas['ActivationOperation'], 'code'>
export type BatchState = Schemas['CurrentActivation']['batchStatus']
export type EndReason = Schemas['ActivationHistoryView']['endReason']

export type CurrentActivation = Omit<
  Nullable<
    Schemas['CurrentActivation'],
    'batchStatus' | 'orderCode' | 'productCode' | 'productName' | 'workOrderCode' | 'remark'
  >,
  'line' | 'operation'
> & { line: ActivationLine; operation: ActivationOperation }

export type EquipmentActivationView = Omit<
  Nullable<Schemas['EquipmentActivationView'], 'name'>,
  'activation' | 'lines' | 'operations'
> & { activation: CurrentActivation | null; lines: ActivationLine[]; operations: ActivationOperation[] }

export type ActivationSearch = NonNullable<paths['/api/production/activations']['get']['parameters']['query']>
export type ActivationPage = Omit<Schemas['PageResultEquipmentActivationView'], 'items'> & {
  items: EquipmentActivationView[]
}
export type ActivationOptions = { lines: ActivationLine[]; operations: ActivationOperation[] }
export type ActivationCandidate = Nullable<Schemas['ActivationCandidate'], 'orderCode' | 'productCode' | 'productName' | 'unit'>
export type ActivateRequest = Schemas['ActivateRequest']

export type ActivationHistoryView = Omit<
  Nullable<
    Schemas['ActivationHistoryView'],
    'equipmentName' | 'workOrderCode' | 'remark' | 'endedBy' | 'endedAt' | 'endReason'
  >,
  'line' | 'operation'
> & { line: ActivationLine; operation: ActivationOperation }
export type ActivationHistorySearch = NonNullable<
  paths['/api/production/activations/history']['get']['parameters']['query']
>
export type ActivationHistoryPage = Omit<Schemas['PageResultActivationHistoryView'], 'items'> & {
  items: ActivationHistoryView[]
}

const ACTIVATIONS = '/api/production/activations'

export const activationApi = {
  search: (query: ActivationSearch) => request<ActivationPage>('GET', ACTIVATIONS, { query }),
  options: () => request<ActivationOptions>('GET', `${ACTIVATIONS}/options`),
  candidates: (equipmentIds: string[], keyword?: string) =>
    request<ActivationCandidate[]>('GET', `${ACTIVATIONS}/candidates`, { query: { equipmentIds, keyword } }),
  activate: (body: ActivateRequest) => request<EquipmentActivationView[]>('POST', ACTIVATIONS, { body }),
  cancel: (ids: string[]) => request<void>('POST', `${ACTIVATIONS}/cancel`, { body: { ids } }),
  history: (query: ActivationHistorySearch) =>
    request<ActivationHistoryPage>('GET', `${ACTIVATIONS}/history`, { query }),
}

/** 工序在当前语言下的名称，没有就用编码 */
export function operationName(op: Pick<ActivationOperation, 'code' | 'names'>, locale: string): string {
  return op.names[locale] ?? op.names['zh-CN'] ?? op.code ?? ''
}

/** 选中的设备里，激活会被顶替的（已经在做别的批次） */
export function replacedBy(rows: EquipmentActivationView[], batchId: string | null): EquipmentActivationView[] {
  return rows.filter((r) => r.activation !== null && r.activation.batchId !== batchId)
}
