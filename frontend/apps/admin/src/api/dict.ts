// 字典配置接口。字典由各模块在代码里声明：系统字典只能改显示名称，业务字典由客户维护值。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
export type DictKind = 'SYSTEM' | 'BUSINESS'
export type DictView = Schemas['DictView']
/** 生成的类型把可以为空的字段写成了必有的，这里改正 */
export type SystemValueView = Omit<Schemas['SystemValueView'], 'version'> & { version: number | null }
export type BusinessValueView = Schemas['BusinessValueView']
export type CreateBusinessValue = Schemas['CreateBusinessValue']
export type UpdateBusinessValue = Schemas['UpdateBusinessValue']
export interface SystemLabelRow {
  value: string
  names: Record<string, string>
  version: number | null
}

const BASE = '/api/platform/dicts'

export const dictApi = {
  list: (kind: DictKind) => request<DictView[]>('GET', BASE, { query: { kind } }),
  labels: () => request<Record<string, Record<string, string>>>('GET', `${BASE}/labels`),
  systemValues: (code: string) => request<SystemValueView[]>('GET', `${BASE}/${code}/system-values`),
  saveSystemLabels: (code: string, rows: SystemLabelRow[]) =>
    request<SystemValueView[]>('PUT', `${BASE}/${code}/system-values`, { body: { rows } }),
  values: (code: string) => request<BusinessValueView[]>('GET', `${BASE}/${code}/values`),
  create: (code: string, body: CreateBusinessValue) =>
    request<BusinessValueView>('POST', `${BASE}/${code}/values`, { body }),
  update: (code: string, id: number, body: UpdateBusinessValue) =>
    request<BusinessValueView>('PUT', `${BASE}/${code}/values/${id}`, { body }),
  remove: (code: string, id: number) => request<void>('DELETE', `${BASE}/${code}/values/${id}`),
  activate: (code: string, ids: number[]) => request<void>('POST', `${BASE}/${code}/values/activate`, { body: { ids } }),
  deactivate: (code: string, ids: number[]) =>
    request<void>('POST', `${BASE}/${code}/values/deactivate`, { body: { ids } }),
}
