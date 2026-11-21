// 工厂结构的两种看法（2026-11-17 决策）：
// - 按产线（ISA-95 层级）：厂区 → 工段 → 产线 → 工位，给工艺、生产用；
// - 按车间（物理位置）：厂区 → 车间 → 工位，给车间管理、设备用。
// 工位只维护一份，两种看法里是同一条数据。产线经过哪些车间、车间里有哪些产线，都由工位推出来。
import type { PlantKind, PlantUnitView } from '@/api/plant'
import type { DataStatus } from '@/components/status/dataStatus'

export type PlantViewMode = 'line' | 'workshop'
export type PlantNode = PlantUnitView & { children?: PlantNode[] }

export interface PlantFilter {
  keyword?: string
  status?: DataStatus
}

/** 某种节点下面可以新建哪些节点（新建下级用）。 */
export const CHILD_KINDS: Record<PlantKind, PlantKind[]> = {
  SITE: ['AREA', 'WORKSHOP'],
  AREA: ['LINE'],
  LINE: ['STATION'],
  WORKSHOP: ['STATION'],
  STATION: [],
}

/** 某种节点的上级必须是哪种节点；厂区没有上级。 */
export const PARENT_KIND: Record<PlantKind, PlantKind | null> = {
  SITE: null,
  AREA: 'SITE',
  WORKSHOP: 'SITE',
  LINE: 'AREA',
  STATION: 'LINE',
}

/** 在某种看法里，节点挂在谁下面：按车间看时，工位挂在它所在的车间下 */
function displayParent(unit: PlantUnitView, mode: PlantViewMode): string | null {
  if (mode === 'workshop' && unit.kind === 'STATION') return unit.workshopId
  return unit.parentId
}

/** 某种看法里显示哪些节点 */
function visibleIn(kind: PlantKind, mode: PlantViewMode): boolean {
  return mode === 'line' ? kind !== 'WORKSHOP' : kind !== 'AREA' && kind !== 'LINE'
}

/**
 * 拼成树，保持后端给的顺序（显示顺序、编码）。
 * 有查询条件时，只留下符合条件的节点和它们的上级，这样还能看出它在哪个分支下面。
 */
export function buildPlantTree(list: PlantUnitView[], mode: PlantViewMode, filter: PlantFilter = {}): PlantNode[] {
  const keyword = filter.keyword?.trim().toLowerCase()
  const shown = list.filter((u) => visibleIn(u.kind, mode))
  const matches = (u: PlantUnitView) =>
    (!keyword || u.code.toLowerCase().includes(keyword) || (u.name ?? '').toLowerCase().includes(keyword)) &&
    (!filter.status || u.status === filter.status)

  const byId = new Map(shown.map((u) => [u.id, u]))
  const keep = new Set<string>()
  for (const u of shown) {
    if (!matches(u)) continue
    for (let cur: PlantUnitView | undefined = u; cur && !keep.has(cur.id); cur = byId.get(displayParent(cur, mode) ?? '')) {
      keep.add(cur.id)
    }
  }

  const nodes = new Map<string, PlantNode>()
  for (const u of shown) if (keep.has(u.id)) nodes.set(u.id, { ...u })
  const roots: PlantNode[] = []
  for (const node of nodes.values()) {
    const parentId = displayParent(node, mode)
    const parent = parentId != null ? nodes.get(parentId) : undefined
    if (parent) (parent.children ??= []).push(node)
    else roots.push(node)
  }
  return roots
}

/** 节点所属的厂区 ID（厂区返回自己）。 */
export function siteOf(list: PlantUnitView[], id: string | null): string | null {
  const byId = new Map(list.map((u) => [u.id, u]))
  let cur = id != null ? byId.get(id) : undefined
  for (let i = 0; cur && cur.kind !== 'SITE' && i < 10; i++) cur = byId.get(cur.parentId ?? '')
  return cur?.kind === 'SITE' ? cur.id : null
}

/**
 * 由工位推出来的关系：产线经过哪些车间、车间里有哪些产线（去重，按工位顺序）。
 * 返回 节点 ID → 相关节点的名称列表。
 */
export function derivedRelations(list: PlantUnitView[]): Map<string, string[]> {
  const byId = new Map(list.map((u) => [u.id, u]))
  const result = new Map<string, string[]>()
  const add = (key: string, name: string | null | undefined) => {
    if (!name) return
    const names = result.get(key) ?? []
    if (!names.includes(name)) names.push(name)
    result.set(key, names)
  }
  for (const station of list) {
    if (station.kind !== 'STATION' || station.parentId == null || station.workshopId == null) continue
    add(station.parentId, byId.get(station.workshopId)?.name)
    add(station.workshopId, byId.get(station.parentId)?.name)
  }
  return result
}
