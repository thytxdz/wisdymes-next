// 物料组接口（2026-11-17 决策，叫法参照 SAP 的 Material Group）：客户维护的分类树。
// 只有顶层组选物料类型，子组继承；物料上只选物料组，物料类型自动带出。
import type { components } from './schema'
import type { MaterialType } from './material'
import { request } from './http'

type Schemas = components['schemas']
/** 生成的类型把可以为空的字段写成了必有的，这里改正 */
export type MaterialGroupView = Omit<
  Schemas['MaterialGroupView'],
  'name' | 'parentId' | 'materialType' | 'effectiveMaterialType'
> & {
  name: string | null
  parentId: string | null
  /** 只有顶层组有（自己选的） */
  materialType: MaterialType | null
  /** 实际的物料类型：顶层组是自己的，子组继承顶层组的 */
  effectiveMaterialType: MaterialType | null
}
export type CreateMaterialGroup = Schemas['CreateMaterialGroup']
export type UpdateMaterialGroup = Schemas['UpdateMaterialGroup']

const BASE = '/api/masterdata/material-groups'

export const materialGroupApi = {
  list: () => request<MaterialGroupView[]>('GET', BASE),
  create: (body: CreateMaterialGroup) => request<MaterialGroupView>('POST', BASE, { body }),
  update: (id: string, body: UpdateMaterialGroup) => request<MaterialGroupView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  activate: (ids: string[]) => request<void>('POST', `${BASE}/activate`, { body: { ids } }),
  deactivate: (ids: string[]) => request<void>('POST', `${BASE}/deactivate`, { body: { ids } }),
}

export type MaterialGroupNode = MaterialGroupView & { children?: MaterialGroupNode[] }

/** 拼成树（保持后端给的顺序）；filter 为真时只保留符合条件的组和它们的上级 */
export function buildGroupTree(
  list: MaterialGroupView[],
  filter: (g: MaterialGroupView) => boolean = () => true,
): MaterialGroupNode[] {
  const byId = new Map(list.map((g) => [g.id, g]))
  const keep = new Set<string>()
  for (const g of list) {
    if (!filter(g)) continue
    for (let cur: MaterialGroupView | undefined = g; cur && !keep.has(cur.id); cur = byId.get(cur.parentId ?? '')) {
      keep.add(cur.id)
    }
  }
  const nodes = new Map<string, MaterialGroupNode>()
  for (const g of list) if (keep.has(g.id)) nodes.set(g.id, { ...g })
  const roots: MaterialGroupNode[] = []
  for (const node of nodes.values()) {
    const parent = node.parentId != null ? nodes.get(node.parentId) : undefined
    if (parent) (parent.children ??= []).push(node)
    else roots.push(node)
  }
  return roots
}
