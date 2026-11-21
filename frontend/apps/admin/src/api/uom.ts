// 计量单位接口（2026-11-17 决策）：同一类别里的单位自动换算，包装类（卷、桶、箱……）要在物料上维护换算。
import { i18n } from '@/locales'
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
export type UomCategory = Schemas['UomView']['category']
/** 生成的类型把可以为空的字段写成了必有的，这里改正：草稿可以没有类别，包装类没有换算系数 */
export type UomView = Omit<Schemas['UomView'], 'category' | 'factor' | 'standardCode'> & {
  category: UomCategory | null
  factor: number | null
  standardCode: string | null
}
export type CreateUom = Schemas['CreateUom']
export type UpdateUom = Schemas['UpdateUom']
export type UomOption = Schemas['UomOption']

export const UOM_CATEGORIES: UomCategory[] = ['MASS', 'LENGTH', 'AREA', 'VOLUME', 'COUNT', 'TIME', 'PACKAGE']

/** 每个类别的换算基准单位（换算系数是"1 个本单位等于多少个基准单位"） */
export const CATEGORY_BASE: Record<UomCategory, string | null> = {
  MASS: 'kg',
  LENGTH: 'm',
  AREA: 'm2',
  VOLUME: 'L',
  COUNT: 'pcs',
  TIME: 's',
  PACKAGE: null,
}

/** 单位在当前语言的名称；没有就用其他语言的，再没有就用编码 */
export function uomName(names: Record<string, string>, code: string): string {
  const locale = i18n.global.locale.value
  return names[locale] || Object.values(names).find((n) => n) || code
}

/** 下拉框里显示的样子，例如"kg（千克）" */
export function uomLabel(option: { code: string; names: Record<string, string> }): string {
  const name = uomName(option.names, option.code)
  return name === option.code ? option.code : `${option.code}（${name}）`
}

const BASE = '/api/masterdata/uoms'

export const uomApi = {
  list: () => request<UomView[]>('GET', BASE),
  options: () => request<UomOption[]>('GET', `${BASE}/options`),
  create: (body: CreateUom) => request<UomView>('POST', BASE, { body }),
  update: (id: string, body: UpdateUom) => request<UomView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
}
