// 客户和供应商接口（2026-11-17 决策）：两张表，字段几乎一样，供应商多一个"供应商类型"。
// 供应商类型（2026-11-18 决策）：系统字典、可以多选，决定哪里能选这个供应商（物料 → 物料类，工装备件 → 工装备件类，设备 → 设备类）。
// 页面共用一个组件（views/masterdata/partner），这里按 kind 选接口。
import type { components, paths } from './schema'
import { request } from './http'

type Schemas = components['schemas']
type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }
type Optional = 'name' | 'shortName' | 'country' | 'address' | 'contactName' | 'contactPhone' | 'contactEmail'

/** 生成的类型把可以为空的字段写成了必有的，这里改正 */
export type CustomerView = Nullable<Schemas['CustomerView'], Optional>
export type SupplierView = Nullable<Schemas['SupplierView'], Optional>
export type SupplierType = Schemas['SupplierView']['supplierTypes'][number]
export type PartnerView = CustomerView & { supplierTypes?: SupplierType[] }
export type PartnerKind = 'customer' | 'supplier'
export type PartnerSearch = NonNullable<paths['/api/masterdata/suppliers']['get']['parameters']['query']>
export type SupplierOption = Nullable<Schemas['SupplierOption'], 'name' | 'shortName'>
export interface TypeOption {
  value: string
  label: string
}
export type PartnerBody = Omit<Schemas['CreateSupplier'], 'supplierTypes'> & { supplierTypes?: SupplierType[] } &
  Partial<Pick<Schemas['UpdateSupplier'], 'version'>>

/** 供应商类型（系统固定，按显示顺序） */
export const SUPPLIER_TYPES: SupplierType[] = ['MATERIAL', 'EQUIPMENT', 'TOOLING_SPARE']
interface Page<T> {
  items: T[]
  total: number
}

const BASE: Record<PartnerKind, string> = {
  customer: '/api/masterdata/customers',
  supplier: '/api/masterdata/suppliers',
}

export function partnerApi(kind: PartnerKind) {
  const base = BASE[kind]
  return {
    search: (query: PartnerSearch) => request<Page<PartnerView>>('GET', base, { query }),
    create: (body: PartnerBody) => request<PartnerView>('POST', base, { body }),
    update: (id: string, body: PartnerBody) => request<PartnerView>('PUT', `${base}/${id}`, { body }),
    remove: (id: string) => request<void>('DELETE', `${base}/${id}`),
    activate: (ids: string[]) => request<void>('POST', `${base}/activate`, { body: { ids } }),
    deactivate: (ids: string[]) => request<void>('POST', `${base}/deactivate`, { body: { ids } }),
  }
}

export const supplierApi = {
  /** 启用的供应商（物料里选供应商用），可以按类型筛选 */
  options: (type?: SupplierType) =>
    request<SupplierOption[]>('GET', `${BASE.supplier}/options`, type ? { query: { type } } : {}),
  /** 供应商类型和显示名称（系统字典，名称客户可以改） */
  types: () => request<TypeOption[]>('GET', `${BASE.supplier}/types`),
}
