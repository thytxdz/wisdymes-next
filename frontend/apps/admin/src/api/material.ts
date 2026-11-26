// 物料接口。类型全部来自后端生成的 schema.d.ts：后端改了字段，这里的类型跟着变，页面没跟上就编译不过。
import type { components, paths } from './schema'
import { download, request } from './http'

type Schemas = components['schemas']
/** 草稿可以先不填完（启用前必填），所以名称、物料组、类型、计量单位可能为 null；生成的类型写成了必有的，这里改正 */
export type MaterialView = Omit<
  Schemas['MaterialView'],
  'name' | 'groupId' | 'groupCode' | 'groupName' | 'type' | 'unit' | 'stockUnit' | 'bomUnit'
> & {
  name: string | null
  /** 物料组 */
  groupId: string | null
  groupCode: string | null
  groupName: string | null
  /** 物料类型，由物料组（顶层组）带出 */
  type: Schemas['MaterialView']['type'] | null
  /** 基本单位 */
  unit: string | null
  /** 库存默认单位，为空表示用基本单位 */
  stockUnit: string | null
  /** BOM 默认单位，为空表示用基本单位 */
  bomUnit: string | null
}
/** 物料自己的换算：1 个 unit = factor 个基本单位 */
export type Conversion = Schemas['Conversion']
/** 物料的一个供应商 */
export type SupplierRef = Omit<Schemas['SupplierRef'], 'name'> & { name: string | null }
export type CreateMaterial = Schemas['CreateMaterial']
export type UpdateMaterial = Schemas['UpdateMaterial']
export type ImportResult = Schemas['MaterialImportResult']
export type MaterialPage = Schemas['PageResultMaterialView']
export type MaterialType = Schemas['MaterialView']['type']
export type MaterialSearch = NonNullable<paths['/api/masterdata/materials']['get']['parameters']['query']>

/** 物料类型（系统固定，决定系统怎么管它）：产品（自己生产的）、物料（采购件）、工装备件。由顶层物料组带出 */
export const MATERIAL_TYPES: MaterialType[] = ['PRODUCT', 'PURCHASED', 'TOOLING_SPARE']

/** 这类物料能关联的供应商类型；产品不关联供应商（2026-11-18 决策） */
export const SUPPLIER_TYPE_OF: Record<MaterialType, 'MATERIAL' | 'TOOLING_SPARE' | null> = {
  PRODUCT: null,
  PURCHASED: 'MATERIAL',
  TOOLING_SPARE: 'TOOLING_SPARE',
}

const BASE = '/api/masterdata/materials'

export const materialApi = {
  search: (query: MaterialSearch) => request<MaterialPage>('GET', BASE, { query }),
  get: (id: string) => request<MaterialView>('GET', `${BASE}/${id}`),
  create: (body: CreateMaterial) => request<MaterialView>('POST', BASE, { body }),
  update: (id: string, body: UpdateMaterial) => request<MaterialView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
  exportExcel: (query: MaterialSearch) => download(`${BASE}/export`, query),
  downloadTemplate: () => download(`${BASE}/import-template`),
  importExcel: (file: File, activate: boolean) => {
    const form = new FormData()
    form.append('file', file)
    return request<ImportResult>('POST', `${BASE}/import`, { body: form, query: { activate } })
  },
}
