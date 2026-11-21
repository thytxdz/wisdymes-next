// 把后端返回的平铺列表拼成树。树形主数据（组织、以后的设备层级等）都可以照着用。
import type { OrgUnitView } from '@/api/orgUnit'
import type { DataStatus } from '@/components/status/dataStatus'

export type OrgNode = OrgUnitView & { children?: OrgNode[] }

export interface OrgFilter {
  keyword?: string
  status?: DataStatus
}

/**
 * 拼成树，保持后端给的顺序（显示顺序、编码）。
 * 有查询条件时，只留下符合条件的组织和它们的上级，这样还能看出它在哪个分支下面。
 */
export function buildOrgTree(list: OrgUnitView[], filter: OrgFilter = {}): OrgNode[] {
  const keyword = filter.keyword?.trim().toLowerCase()
  const matches = (o: OrgUnitView) =>
    (!keyword || o.code.toLowerCase().includes(keyword) || (o.name ?? '').toLowerCase().includes(keyword)) &&
    (!filter.status || o.status === filter.status)

  const byId = new Map(list.map((o) => [o.id, o]))
  const keep = new Set<string>()
  for (const o of list) {
    if (!matches(o)) continue
    // 自己和所有上级都留下；碰到已经留下的就不用再往上找
    for (let cur: OrgUnitView | undefined = o; cur && !keep.has(cur.id); cur = byId.get(cur.parentId ?? '')) {
      keep.add(cur.id)
    }
  }

  const nodes = new Map<string, OrgNode>()
  for (const o of list) if (keep.has(o.id)) nodes.set(o.id, { ...o })
  const roots: OrgNode[] = []
  for (const node of nodes.values()) {
    const parent = node.parentId != null ? nodes.get(node.parentId) : undefined
    if (parent) (parent.children ??= []).push(node)
    else roots.push(node)
  }
  return roots
}

/** 一个组织和它全部下级的 ID。编辑时，这些都不能选作新的上级。 */
export function subtreeIds(list: OrgUnitView[], rootId: string): Set<string> {
  const ids = new Set([rootId])
  let added = true
  while (added) {
    added = false
    for (const o of list) {
      if (o.parentId != null && ids.has(o.parentId) && !ids.has(o.id)) {
        ids.add(o.id)
        added = true
      }
    }
  }
  return ids
}
