// 物料接口。类型全部来自后端生成的 schema.d.ts：后端改了字段，这里的类型跟着变，页面没跟上就编译不过。
import type { components, paths } from './schema'
import { download, request } from './http'

type Schemas = components['schemas']
export type MaterialView = Schemas['MaterialView']
export type CreateMaterial = Schemas['CreateMaterial']
export type UpdateMaterial = Schemas['UpdateMaterial']
export type ImportResult = Schemas['ImportResult']
export type MaterialPage = Schemas['PageResultMaterialView']
export type MaterialType = MaterialView['type']
export type MaterialSearch = NonNullable<paths['/api/masterdata/materials']['get']['parameters']['query']>

export const MATERIAL_TYPES: MaterialType[] = ['RAW', 'SEMI_FINISHED', 'FINISHED', 'AUXILIARY', 'PACKAGING']

const BASE = '/api/masterdata/materials'

export const materialApi = {
  search: (query: MaterialSearch) => request<MaterialPage>('GET', BASE, { query }),
  get: (id: number) => request<MaterialView>('GET', `${BASE}/${id}`),
  create: (body: CreateMaterial) => request<MaterialView>('POST', BASE, { body }),
  update: (id: number, body: UpdateMaterial) => request<MaterialView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: number) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: number[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: number[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
  exportExcel: (query: MaterialSearch) => download(`${BASE}/export`, query),
  downloadTemplate: () => download(`${BASE}/import-template`),
  importExcel: (file: File, activate: boolean) => {
    const form = new FormData()
    form.append('file', file)
    return request<ImportResult>('POST', `${BASE}/import`, { body: form, query: { activate } })
  },
}
