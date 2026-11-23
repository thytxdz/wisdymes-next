// BOM 编辑页的数据模型和计算，规则和后端 BomService 一致（2026-11-21 决策）。
import type {
  AlternateInput,
  ItemInput,
  ItemView,
  MaterialOption,
  OperationGroup,
  OperationOption,
  TreeNode,
  UnitOption,
} from '@/api/bom'

export interface EditAlternate {
  key: string
  materialId: string | null
  quantity: number | null
  unit: string | null
  processLoss: number | null
  operationalLoss: number | null
  fixedLoss: number | null
  remark: string
}

export interface EditItem {
  key: string
  operationId: string | null
  materialId: string | null
  quantity: number | null
  unit: string | null
  processLoss: number | null
  operationalLoss: number | null
  fixedLoss: number | null
  allowMix: boolean
  remark: string
  alternates: EditAlternate[]
}

let seq = 0
const nextKey = () => `k${++seq}`

export function newItem(operationId: string | null = null): EditItem {
  return {
    key: nextKey(),
    operationId,
    materialId: null,
    quantity: null,
    unit: null,
    processLoss: null,
    operationalLoss: null,
    fixedLoss: null,
    allowMix: false,
    remark: '',
    alternates: [],
  }
}

/** 新增替代料：用量、单位和损耗默认复制主料（换了物料后单位换算不了时再清掉单位） */
export function newAlternate(item: EditItem): EditAlternate {
  return {
    key: nextKey(),
    materialId: null,
    quantity: item.quantity,
    unit: item.unit,
    processLoss: item.processLoss,
    operationalLoss: item.operationalLoss,
    fixedLoss: item.fixedLoss,
    remark: '',
  }
}

export function fromView(items: ItemView[]): EditItem[] {
  return items.map((i) => ({
    key: nextKey(),
    operationId: i.operationId,
    materialId: i.materialId,
    quantity: i.quantity,
    unit: i.unit,
    processLoss: i.processLoss,
    operationalLoss: i.operationalLoss,
    fixedLoss: i.fixedLoss,
    allowMix: i.allowMix,
    remark: i.remark ?? '',
    alternates: i.alternates.map((a) => ({
      key: nextKey(),
      materialId: a.materialId,
      quantity: a.quantity,
      unit: a.unit,
      processLoss: a.processLoss,
      operationalLoss: a.operationalLoss,
      fixedLoss: a.fixedLoss,
      remark: a.remark ?? '',
    })),
  }))
}

/** 没选物料的行（和替代料）不提交 */
export function toInputs(items: EditItem[]): ItemInput[] {
  return items
    .filter((i) => i.materialId)
    .map((i) => ({
      operationId: i.operationId,
      materialId: i.materialId!,
      quantity: i.quantity,
      unit: i.unit,
      processLoss: i.processLoss,
      operationalLoss: i.operationalLoss,
      fixedLoss: i.fixedLoss,
      allowMix: i.allowMix,
      remark: i.remark.trim() || null,
      alternates: i.alternates
        .filter((a) => a.materialId)
        .map<AlternateInput>((a) => ({
          materialId: a.materialId!,
          quantity: a.quantity,
          unit: a.unit,
          processLoss: a.processLoss,
          operationalLoss: a.operationalLoss,
          fixedLoss: a.fixedLoss,
          remark: a.remark.trim() || null,
        })),
    }))
}

/** 标准用量 = 理论用量 ÷ (1 − 工艺损耗率) ÷ (1 − 生产损耗率)，保留 6 位小数；不含固定损耗 */
export function standardQuantity(
  quantity: number | null,
  processLoss: number | null,
  operationalLoss: number | null,
): number | null {
  if (quantity === null || quantity === undefined) return null
  let result = quantity
  for (const loss of [processLoss, operationalLoss]) {
    if (loss === null || loss === undefined || loss <= 0) continue
    if (loss >= 100) return null
    result = result / (1 - loss / 100)
  }
  return Math.round(result * 1e6) / 1e6
}

/**
 * 物料可以用的单位：基本单位、物料自己维护了换算的单位、和基本单位同类别（不是包装类）的启用单位。
 * 后端按同样的规则检查。
 */
export function convertibleUnits(material: MaterialOption | undefined, units: UnitOption[]): string[] {
  if (!material?.unit) return []
  const result = new Set<string>([material.unit, ...material.extraUnits])
  const base = units.find((u) => u.code === material.unit)
  if (base?.category && base.category !== 'PACKAGE') {
    for (const u of units) {
      if (u.category === base.category && u.status === 'ACTIVE') result.add(u.code)
    }
  }
  return [...result]
}

/** 选了物料后默认带出的单位：BOM 默认单位，没有就用基本单位 */
export const defaultUnit = (material: MaterialOption | undefined) => material?.bomUnit ?? material?.unit ?? null

/** 行的问题（保存前在页面上提示）：同一工序 + 物料重复、替代料和主料相同或重复。返回翻译键 */
export function itemErrors(items: EditItem[]): Map<string, string> {
  const errors = new Map<string, string>()
  const seen = new Set<string>()
  for (const item of items) {
    if (!item.materialId) continue
    const key = `${item.operationId}/${item.materialId}`
    if (seen.has(key)) errors.set(item.key, 'bom.error.itemDuplicated')
    seen.add(key)
    const alternates = new Set<string>()
    for (const a of item.alternates) {
      if (!a.materialId) continue
      if (a.materialId === item.materialId || alternates.has(a.materialId)) {
        errors.set(item.key, 'bom.error.alternateDuplicated')
      }
      alternates.add(a.materialId)
    }
  }
  return errors
}

export interface OperationChoiceGroup {
  label: string
  /** 流程的状态，不是启用时在分组名后面标出 */
  status: string | null
  options: OperationOption[]
}

/**
 * 工序下拉的分组：产出这个产品的工艺流程（每个流程一组）；showAll 或者一个流程都没有时，最后加"全部工序"。
 * 已经选了、但不在这些分组里的工序放进"其他"组，免得下拉框里显示成 ID。
 */
export function operationChoiceGroups(
  groups: OperationGroup[],
  operations: OperationOption[],
  showAll: boolean,
  selected: (string | null)[],
  labels: { all: string; other: string },
): OperationChoiceGroup[] {
  const byId = new Map(operations.map((o) => [o.id, o]))
  const result: OperationChoiceGroup[] = groups.map((g) => ({
    label: g.routeLabel,
    status: g.routeStatus === 'ACTIVE' ? null : g.routeStatus,
    options: g.operationIds.map((id) => byId.get(id)).filter((o): o is OperationOption => !!o),
  }))
  const listed = new Set(result.flatMap((g) => g.options.map((o) => o.id)))
  if (showAll || groups.length === 0) {
    result.push({ label: labels.all, status: null, options: operations.filter((o) => !listed.has(o.id)) })
    operations.forEach((o) => listed.add(o.id))
  }
  const others = [...new Set(selected)]
    .filter((id): id is string => !!id && !listed.has(id))
    .map((id) => byId.get(id))
    .filter((o): o is OperationOption => !!o)
  if (others.length > 0) result.push({ label: labels.other, status: null, options: others })
  return result
}

/** 多层展开的表格行：el-table 的树形数据要唯一的 key */
export interface TreeRow extends Omit<TreeNode, 'children'> {
  key: string
  children: TreeRow[]
}

export function treeRows(nodes: TreeNode[], prefix = ''): TreeRow[] {
  return nodes.map((n, i) => {
    const key = `${prefix}${i}`
    return { ...n, key, children: treeRows(n.children, `${key}-`) }
  })
}
