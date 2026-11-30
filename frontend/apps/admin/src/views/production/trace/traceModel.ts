// 产品追溯页面的纯逻辑（2026-11-29）：工序节点、在制品筛选、数量显示。页面只负责展示。
import type { Certainty, TraceResult, TraceStep, TraceWip } from '@/api/trace'

export interface RouteRow {
  workOrderId: string
  workOrderCode: string
  materialCode: string | null
  materialName: string | null
  steps: TraceStep[]
}

/** 按工单流程把步骤排成一行一行（工单按开工先后，后端已排好） */
export function routeRows(result: TraceResult | null): RouteRow[] {
  if (!result) return []
  const byId = new Map(result.steps.map((s) => [s.stepId, s]))
  return result.routes.map((r) => ({
    workOrderId: r.workOrderId,
    workOrderCode: r.workOrderCode,
    materialCode: r.materialCode,
    materialName: r.materialName,
    steps: r.stepIds.map((id) => byId.get(id)).filter((s): s is TraceStep => !!s),
  }))
}

/** 默认选中的步骤：查询对象经过的最后一个；没有时选第一个有在制品的 */
export function defaultStep(result: TraceResult | null): TraceStep | null {
  if (!result) return null
  const steps = routeRows(result).flatMap((r) => r.steps)
  const queried = steps.filter((s) => s.status === 'query')
  if (queried.length) return queried[queried.length - 1] ?? null
  return steps.find((s) => s.wipCount > 0) ?? null
}

export interface WipFilter {
  relation?: string
  certainty?: Certainty
}

/** 某个步骤的过站记录；查询对象排最前，其余按进站时间 */
export function wipsOfStep(result: TraceResult | null, stepId: string | null, filter: WipFilter = {}): TraceWip[] {
  if (!result || !stepId) return []
  return result.wips
    .filter((w) => w.stepId === stepId)
    .filter((w) => !filter.relation || w.relation === filter.relation)
    .filter((w) => !filter.certainty || w.certainty === filter.certainty)
    .sort((a, b) => {
      if ((a.relation === 'self') !== (b.relation === 'self')) return a.relation === 'self' ? -1 : 1
      return a.inTime.localeCompare(b.inTime)
    })
}

/** 数量显示：整数不带小数，其余最多 3 位 */
export function qty(v: number | string | null | undefined): string {
  if (v === null || v === undefined || v === '') return '-'
  const n = Number(v)
  if (Number.isNaN(n)) return String(v)
  return Number.isInteger(n) ? String(n) : String(Math.round(n * 1000) / 1000)
}

/** 节点角标：合格产出 + 单位；没有在制品时是 0 */
export function badge(step: TraceStep): string {
  if (!step.wipCount) return '0'
  return `${qty(step.outQty)} ${step.uom}`
}

/** 确定程度对应的标签颜色 */
export function certaintyTag(c: Certainty): 'success' | 'warning' | 'primary' {
  return c === 'CONFIRMED' ? 'success' : c === 'POSSIBLE' ? 'warning' : 'primary'
}

/** 在当前追溯结果里找某个条码的过站记录（最后一次），用来在流程图上定位；不在范围里时为空 */
export function locateWip(result: TraceResult | null, code: string): TraceWip | null {
  if (!result) return null
  const passes = result.wips.filter((w) => w.code === code)
  if (!passes.length) return null
  return passes.reduce((a, b) => (a.inTime >= b.inTime ? a : b))
}
