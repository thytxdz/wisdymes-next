// 组织架构接口。后端返回平铺的列表，树由 views/platform/org/orgTree.ts 拼出来。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
/** 生成的类型把 parentId 写成了必有的数字，实际上最顶层的组织是 null，这里改正 */
export type OrgUnitView = Omit<Schemas['OrgUnitView'], 'parentId' | 'name'> & { parentId: string | null; name: string | null }
export type CreateOrgUnit = Schemas['CreateOrgUnit']
export type UpdateOrgUnit = Schemas['UpdateOrgUnit']

const BASE = '/api/platform/org-units'

export const orgUnitApi = {
  list: () => request<OrgUnitView[]>('GET', BASE),
  create: (body: CreateOrgUnit) => request<OrgUnitView>('POST', BASE, { body }),
  update: (id: string, body: UpdateOrgUnit) => request<OrgUnitView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
}
