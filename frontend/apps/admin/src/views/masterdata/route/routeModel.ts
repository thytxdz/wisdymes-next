// 工艺流程编辑的数据模型（流程图视图和表格视图共用同一份数据）。规则和后端 RouteService 一致：
// - 一个流程 = 1～多段 + 0～多条 NG 分支；同一道工序在一个流程里只出现一次；
// - 段 = 在同一组产线上连续做完的几道工序，做完流向"下一段"的第一步；几段流向同一段就是合并（Y 型）；
//   没有下一段的是最后一段，产出产品；下一段不能成环；一段里不能同时有正极和负极的工序，正极段也不能流向负极段；
// - NG 分支从有判定参数的步骤出来，每步最多一条；走完回到同一段上不晚于来源的一步，或待处置；
// - 安全流转时间定义在产出的那一步（A）上：A 出站后最长多久内必须投入下一道工序（B），在 B 投料时校验。
// - 跨工序时间限制：起始工序完成 → 结束工序进站；结束在起始后面（同一段后面几步，或顺着下一段走得到），
//   相邻的两步只能填最短（最长用起始工序的安全流转时间），两道都不能是 NG 分支里的步骤。
// 用户按正向思路搭：先建一段、选产线、点工序加到段尾，再"接下一段"或"合并到"另一段。
// 页面上不让做出不合法的结构：这里的函数在操作前检查，返回错误的翻译键。
import type { Polarity } from '@/api/operation'
import type { BranchInput, BranchKind, BranchView, NgEnd, OperationChoice, TimeLimitInput, TimeLimitView } from '@/api/route'

/** 页面上的时间都按小时填，保存时安全流转时间换成分钟、加工时长换成秒 */
export interface EditStep {
  operationId: string
  /** 安全流转时间：这一步出站后，最长多久内必须投入下一道工序 */
  safeTransferHours: number | null
  /** 最短、最长加工时长（进站 → 出站），烘烤、静置这类工序用 */
  minProcessHours: number | null
  maxProcessHours: number | null
  /** 标准节拍，一般模组、PACK 工位用 */
  cycleSeconds: number | null
  /** 在制品主单位：这一步产出品的单位 */
  wipUnit: string | null
  /** 半成品单位和折算系数：1 个在制品主单位 = 多少个本工艺段的半成品单位（例如 1 kg 浆料 = 多少 m 分切极卷） */
  semiUnit: string | null
  semiFactor: number | null
  /** 成品单位和折算系数：1 个在制品主单位 = 多少个最终成品（例如 1 m 涂布极卷 = 多少个电芯） */
  finishedUnit: string | null
  finishedFactor: number | null
  /** 标准合格率（%） */
  yieldPercent: number | null
  /** 工序复投次数 */
  maxRefeeds: number | null
  remark: string
}

export interface EditBranch {
  key: string
  kind: BranchKind
  /** 段的产出物料（和别的段合并时启用前必填） */
  outputMaterialId: string | null
  /** 段：流向哪一段（key），空 = 最后一段 */
  nextKey: string | null
  /** NG 分支：来源步骤 */
  targetOperationId: string | null
  endType: NgEnd
  returnOperationId: string | null
  lineIds: string[]
  steps: EditStep[]
}

export type Operations = Map<string, OperationChoice>

let nextKey = 1
const newKey = () => `b${nextKey++}`

export function newBranch(kind: BranchKind, init: Partial<EditBranch> = {}): EditBranch {
  return {
    key: newKey(),
    kind,
    outputMaterialId: null,
    nextKey: null,
    targetOperationId: null,
    endType: 'HOLD',
    returnOperationId: null,
    lineIds: [],
    steps: [],
    ...init,
  }
}

export function newStep(operationId: string): EditStep {
  return {
    operationId,
    safeTransferHours: null,
    minProcessHours: null,
    maxProcessHours: null,
    cycleSeconds: null,
    wipUnit: null,
    semiUnit: null,
    semiFactor: null,
    finishedUnit: null,
    finishedFactor: null,
    yieldPercent: null,
    maxRefeeds: null,
    remark: '',
  }
}

const round2 = (n: number) => Math.round(n * 100) / 100
const toHours = (minutes: number | null) => (minutes === null ? null : round2(minutes / 60))
const toMinutes = (hours: number | null) => (hours === null || hours === undefined ? undefined : Math.round(hours * 60))
const secondsToHours = (seconds: number | null) => (seconds === null ? null : round2(seconds / 3600))
const hoursToSeconds = (hours: number | null) => (hours === null || hours === undefined ? undefined : Math.round(hours * 3600))
const orUndefined = <T>(v: T | null) => v ?? undefined

/** 一步自己的字段有什么问题（翻译键），和后端一致；没有返回 null */
export function stepError(s: EditStep): string | null {
  if (s.minProcessHours !== null && s.maxProcessHours !== null && s.minProcessHours > s.maxProcessHours) {
    return 'route.stepError.processRange'
  }
  if (!s.semiUnit !== (s.semiFactor === null) || !s.finishedUnit !== (s.finishedFactor === null)) {
    return 'route.stepError.factorPair'
  }
  if (!s.wipUnit && (s.semiUnit || s.finishedUnit)) return 'route.stepError.wipUnitFirst'
  return null
}

export function fromView(branches: BranchView[]): EditBranch[] {
  if (branches.length === 0) return [newBranch('SEGMENT')]
  const result = branches.map((b) =>
    newBranch(b.kind, {
      outputMaterialId: b.outputMaterialId,
      targetOperationId: b.targetOperationId,
      endType: b.endType ?? 'HOLD',
      returnOperationId: b.returnOperationId,
      lineIds: b.lines.map((l) => String(l.id)),
      steps: b.steps.map((s) => ({
        operationId: s.operationId,
        safeTransferHours: toHours(s.safeTransferMinutes),
        minProcessHours: secondsToHours(s.minProcessSeconds),
        maxProcessHours: secondsToHours(s.maxProcessSeconds),
        cycleSeconds: s.cycleSeconds,
        wipUnit: s.wipUnit,
        semiUnit: s.semiUnit,
        semiFactor: s.semiFactor,
        finishedUnit: s.finishedUnit,
        finishedFactor: s.finishedFactor,
        yieldPercent: s.yieldPercent,
        maxRefeeds: s.maxRefeeds,
        remark: s.remark ?? '',
      })),
    }),
  )
  branches.forEach((b, i) => {
    if (b.next !== null && result[b.next]) result[i]!.nextKey = result[b.next]!.key
  })
  return result
}

export function toInputs(branches: EditBranch[]): BranchInput[] {
  const index = new Map(branches.map((b, i) => [b.key, i]))
  return branches.map((b) => {
    const segment = b.kind === 'SEGMENT'
    const back = b.kind === 'NG' && b.endType === 'RETURN'
    return {
      kind: b.kind,
      outputMaterialId: segment ? (b.outputMaterialId ?? undefined) : undefined,
      next: segment && b.nextKey ? index.get(b.nextKey) : undefined,
      targetOperationId: segment ? undefined : (b.targetOperationId ?? undefined),
      endType: segment ? undefined : b.endType,
      returnOperationId: back ? (b.returnOperationId ?? undefined) : undefined,
      lineIds: segment ? b.lineIds : [],
      steps: b.steps.map((s) => ({
        operationId: s.operationId,
        safeTransferMinutes: toMinutes(s.safeTransferHours),
        minProcessSeconds: hoursToSeconds(s.minProcessHours),
        maxProcessSeconds: hoursToSeconds(s.maxProcessHours),
        cycleSeconds: orUndefined(s.cycleSeconds),
        wipUnit: orUndefined(s.wipUnit),
        semiUnit: orUndefined(s.semiUnit),
        semiFactor: orUndefined(s.semiFactor),
        finishedUnit: orUndefined(s.finishedUnit),
        finishedFactor: orUndefined(s.finishedFactor),
        yieldPercent: orUndefined(s.yieldPercent),
        maxRefeeds: orUndefined(s.maxRefeeds),
        remark: s.remark,
      })),
    }
  })
}

export const segmentsOf = (branches: EditBranch[]) => branches.filter((b) => b.kind === 'SEGMENT')

/** 流向这一段的段 */
export const incoming = (branches: EditBranch[], key: string) =>
  branches.filter((b) => b.kind === 'SEGMENT' && b.nextKey === key)

/** 没有下一段的段（启用前只能有一个） */
export const finals = (branches: EditBranch[]) => segmentsOf(branches).filter((b) => !b.nextKey)

/** 第几段（从 1 开始，按列表顺序） */
export const segmentNo = (branches: EditBranch[], key: string) => segmentsOf(branches).findIndex((b) => b.key === key) + 1

/** 一道工序在哪段（或 NG 分支）的第几步 */
export function locate(branches: EditBranch[], operationId: string): { branch: EditBranch; index: number } | null {
  for (const branch of branches) {
    const index = branch.steps.findIndex((s) => s.operationId === operationId)
    if (index >= 0) return { branch, index }
  }
  return null
}

export function usedOperations(branches: EditBranch[]): Set<string> {
  return new Set(branches.flatMap((b) => b.steps.map((s) => s.operationId)))
}

/** 一段的极性：第一个正极或负极工序的极性，都不区分时是 NONE */
export function segmentPolarity(branch: EditBranch, operations: Operations): Polarity {
  for (const s of branch.steps) {
    const p = operations.get(s.operationId)?.polarity
    if (p && p !== 'NONE') return p
  }
  return 'NONE'
}

/** NG 分支在来源那段的产线上做；段用自己的产线 */
export function linesOf(branches: EditBranch[], branch: EditBranch): string[] {
  if (branch.kind === 'SEGMENT') return branch.lineIds
  const source = branch.targetOperationId ? locate(branches, branch.targetOperationId) : null
  return source ? source.branch.lineIds : []
}

const hasLine = (op: OperationChoice, lineId: string) => op.lineIds.some((x) => String(x) === lineId)

/** 工序在这些产线上都有工位（没选产线时算有） */
export const coversLines = (op: OperationChoice, lineIds: string[]) => lineIds.every((l) => hasLine(op, l))

/**
 * 选了多条产线，但没有一道（没停用的）工序在每条线上都有工位。一段里的多条产线应该是能互相替代的同类产线，
 * 例如正极线和装配线就该分成两段，所以工序面板（按交集筛选）会是空的，要告诉用户原因。
 */
export const noCommonOperations = (operations: OperationChoice[], lineIds: string[]) =>
  lineIds.length > 1 && !operations.some((o) => o.status !== 'INACTIVE' && coversLines(o, lineIds))

/** 工序在所属段的产线上没有工位的：工序 ID → 缺工位的产线 */
export function liveGaps(branches: EditBranch[], operations: Operations): Map<string, string[]> {
  const result = new Map<string, string[]>()
  for (const b of branches) {
    const lines = linesOf(branches, b)
    for (const s of b.steps) {
      const op = operations.get(s.operationId)
      if (!op) continue
      const missing = lines.filter((l) => !hasLine(op, l))
      if (missing.length > 0) result.set(s.operationId, missing)
    }
  }
  return result
}

/** 能不能把工序放进这段（或 NG 分支）；不能时返回错误的翻译键 */
export function insertError(
  branches: EditBranch[],
  branch: EditBranch,
  op: OperationChoice,
  operations: Operations,
): string | null {
  if (usedOperations(branches).has(op.id)) return 'route.error.duplicated'
  if (branch.kind === 'SEGMENT' && op.polarity !== 'NONE') {
    const p = segmentPolarity(branch, operations)
    if (p !== 'NONE' && p !== op.polarity) return 'route.error.polarity'
    // 和下一段、流入这一段的段也不能正负极相反
    const next = branch.nextKey ? branches.find((b) => b.key === branch.nextKey) : undefined
    const neighbours = [...(next ? [next] : []), ...incoming(branches, branch.key)]
    if (neighbours.some((b) => ![op.polarity, 'NONE'].includes(segmentPolarity(b, operations)))) {
      return 'route.error.neighbourPolarity'
    }
  }
  return null
}

export function insertStep(branch: EditBranch, index: number, operationId: string) {
  branch.steps.splice(Math.max(0, Math.min(index, branch.steps.length)), 0, newStep(operationId))
}

export function moveStep(branch: EditBranch, operationId: string, delta: -1 | 1) {
  const i = branch.steps.findIndex((s) => s.operationId === operationId)
  const j = i + delta
  if (i < 0 || j < 0 || j >= branch.steps.length) return
  ;[branch.steps[i], branch.steps[j]] = [branch.steps[j]!, branch.steps[i]!]
}

/** 删一步，并清掉指向它的引用（见 cleanReferences） */
export function removeStep(branches: EditBranch[], operationId: string): EditBranch[] {
  for (const b of branches) b.steps = b.steps.filter((s) => s.operationId !== operationId)
  return cleanReferences(branches)
}

/** 删掉一段或一条 NG 分支；删的是最后剩下的一段时换成一个空段 */
export function removeBranch(branches: EditBranch[], key: string): EditBranch[] {
  const result = branches.filter((b) => b.key !== key)
  return cleanReferences(segmentsOf(result).length > 0 ? result : [newBranch('SEGMENT'), ...result])
}

/** 从 from 顺着"下一段"走，会不会走到 to */
function reaches(branches: EditBranch[], from: string | null, to: string): boolean {
  const seen = new Set<string>()
  let key = from
  while (key && !seen.has(key)) {
    if (key === to) return true
    seen.add(key)
    key = branches.find((b) => b.key === key)?.nextKey ?? null
  }
  return false
}

/** 这一段可以流向的段：别的段、不会成环；正极段不流向负极段（反过来也一样） */
export function nextChoices(branches: EditBranch[], branch: EditBranch, operations: Operations): EditBranch[] {
  const p = segmentPolarity(branch, operations)
  return segmentsOf(branches).filter((b) => {
    if (b.key === branch.key || reaches(branches, b.key, branch.key)) return false
    const q = segmentPolarity(b, operations)
    return p === 'NONE' || q === 'NONE' || p === q
  })
}

/** 流向的那段有不止一段流入（合并）时，产出物料启用前必填 */
export const isMerge = (branches: EditBranch[], branch: EditBranch) =>
  !!branch.nextKey && incoming(branches, branch.nextKey).length > 1

/**
 * 结构改了以后清理引用：下一段没了或会成环就清空；NG 分支的来源没了就删掉这条分支；
 * 返回点不在来源那段上、或者晚于来源了就改成待处置。
 */
export function cleanReferences(branches: EditBranch[]): EditBranch[] {
  for (const b of branches) {
    if (b.kind !== 'SEGMENT' || !b.nextKey) continue
    const next = branches.find((x) => x.key === b.nextKey)
    if (!next || next.kind !== 'SEGMENT' || next.key === b.key || reaches(branches, next.nextKey, b.key)) {
      b.nextKey = null
    }
  }
  const result = branches.filter((b) => {
    if (b.kind !== 'NG') return true
    const source = b.targetOperationId ? locate(branches, b.targetOperationId) : null
    return !!source && source.branch.kind === 'SEGMENT'
  })
  for (const b of result) {
    if (b.kind !== 'NG' || b.endType !== 'RETURN') continue
    const source = locate(result, b.targetOperationId!)!
    const back = b.returnOperationId ? locate(result, b.returnOperationId) : null
    if (!back || back.branch !== source.branch || back.index > source.index) {
      b.endType = 'HOLD'
      b.returnOperationId = null
    }
  }
  return result
}

/** 这一步能不能拉出 NG 分支 */
export function canAddNg(branches: EditBranch[], operationId: string, op: OperationChoice | undefined): boolean {
  const at = locate(branches, operationId)
  return (
    !!op?.judgeable &&
    !!at &&
    at.branch.kind === 'SEGMENT' &&
    !branches.some((b) => b.kind === 'NG' && b.targetOperationId === operationId)
  )
}

/** NG 分支可以回到的步骤：来源那段上、不晚于来源的步骤 */
export function returnChoices(branches: EditBranch[], ng: EditBranch): string[] {
  const source = ng.targetOperationId ? locate(branches, ng.targetOperationId) : null
  if (!source) return []
  return source.branch.steps.slice(0, source.index + 1).map((s) => s.operationId)
}

// ---------- 跨工序时间限制 ----------

export interface EditLimit {
  key: string
  fromOperationId: string | null
  toOperationId: string | null
  /** 页面上按小时填，保存时换成分钟 */
  minHours: number | null
  maxHours: number | null
  remark: string
}

export function newLimit(init: Partial<EditLimit> = {}): EditLimit {
  return { key: newKey(), fromOperationId: null, toOperationId: null, minHours: null, maxHours: null, remark: '', ...init }
}

export function limitsFromView(list: TimeLimitView[]): EditLimit[] {
  return list.map((l) =>
    newLimit({
      fromOperationId: l.fromOperationId,
      toOperationId: l.toOperationId,
      minHours: toHours(l.minMinutes),
      maxHours: toHours(l.maxMinutes),
      remark: l.remark ?? '',
    }),
  )
}

export function toLimitInputs(limits: EditLimit[]): TimeLimitInput[] {
  return limits.map((l) => ({
    fromOperationId: l.fromOperationId ?? '',
    toOperationId: l.toOperationId ?? '',
    minMinutes: toMinutes(l.minHours),
    maxMinutes: toMinutes(l.maxHours),
    remark: l.remark,
  }))
}

/** 时间限制可以选的工序：各段的步骤，按段的顺序 */
export function limitChoices(branches: EditBranch[]): string[] {
  return segmentsOf(branches).flatMap((b) => b.steps.map((s) => s.operationId))
}

/**
 * 从 from 往后走几步到 to：同一段里数下标，跨段时顺着"下一段"走；走不到返回 -1。
 * 1 表示相邻（同一段的下一步，或 from 是段的最后一步、to 是下一段的第一步）。和后端 RouteService.distance 一致。
 */
export function stepDistance(branches: EditBranch[], from: string, to: string): number {
  const start = locate(branches, from)
  const end = locate(branches, to)
  if (!start || !end) return -1
  if (start.branch === end.branch) return end.index > start.index ? end.index - start.index : -1
  let steps = start.branch.steps.length - start.index
  const seen = new Set<string>()
  let key = start.branch.nextKey
  while (key && !seen.has(key)) {
    seen.add(key)
    const b = branches.find((x) => x.key === key)
    if (!b) return -1
    if (b === end.branch) return steps + end.index
    steps += b.steps.length
    key = b.nextKey
  }
  return -1
}

/** 第 index 行时间限制的问题（翻译键），没有问题返回 null。规则和后端一致 */
export function limitError(branches: EditBranch[], limits: EditLimit[], index: number): string | null {
  const l = limits[index]!
  if (!l.fromOperationId || !l.toOperationId) return 'route.limit.error.incomplete'
  for (const id of [l.fromOperationId, l.toOperationId]) {
    if (locate(branches, id)?.branch.kind !== 'SEGMENT') return 'route.limit.error.step'
  }
  if (l.minHours === null && l.maxHours === null) return 'route.limit.error.value'
  if (l.minHours !== null && l.maxHours !== null && l.minHours > l.maxHours) return 'route.limit.error.range'
  const distance = stepDistance(branches, l.fromOperationId, l.toOperationId)
  if (distance <= 0) return 'route.limit.error.order'
  if (distance === 1 && l.maxHours !== null) return 'route.limit.error.adjacent'
  const same = limits
    .slice(0, index)
    .some((x) => x.fromOperationId === l.fromOperationId && x.toOperationId === l.toOperationId)
  return same ? 'route.limit.error.duplicated' : null
}
