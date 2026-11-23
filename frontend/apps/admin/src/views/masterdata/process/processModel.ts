// 工艺标准和配方编辑页的数据模型和计算，规则和后端 ProcessStandardService / RecipeService 一致（2026-11-21 决策）。
import type {
  FormationStep,
  FormationStepType,
  MixingAction,
  MixingStep,
  OperationGroup,
  ProcessParam,
  RecipeMaterial,
} from '@/api/process'

/** 工序参数的编辑行（工艺标准、配方共用） */
export interface ParamRow {
  paramId: string
  lowerLimit: number | null
  target: number | null
  upperLimit: number | null
  targetText: string | null
  remark: string
  /** 工艺标准里：这个产品把它标为特殊特性（不算"填了值"） */
  special: boolean
}

/** 参数类型的显示顺序 */
const TYPE_ORDER = ['PRODUCT', 'SETTING', 'PROCESS']

/** 工艺流程里产出这个产品的工序（去重，按流程里的先后） */
export function groupOperationIds(groups: OperationGroup[]): string[] {
  return [...new Set(groups.flatMap((g) => g.operationIds))]
}

/** 某道工序、某几类参数的编辑行：已有的值带出来，没有的给空行 */
export function paramRows(
  params: ProcessParam[],
  operationId: string,
  types: string[],
  values: Map<string, Partial<ParamRow>>,
): ParamRow[] {
  return params
    .filter((p) => p.operationId === operationId && types.includes(p.paramType))
    .sort((a, b) => TYPE_ORDER.indexOf(a.paramType) - TYPE_ORDER.indexOf(b.paramType))
    .map((p) => {
      const v = values.get(p.id) ?? {}
      return {
        paramId: p.id,
        lowerLimit: v.lowerLimit ?? null,
        target: v.target ?? null,
        upperLimit: v.upperLimit ?? null,
        targetText: v.targetText ?? null,
        remark: v.remark ?? '',
        special: v.special ?? false,
      }
    })
}

/** 这一行填了东西没有 */
export function rowFilled(r: ParamRow): boolean {
  return (
    r.lowerLimit !== null || r.target !== null || r.upperLimit !== null || !!r.targetText?.trim() || !!r.remark.trim()
  )
}

/** 下限 ≤ 标准值 ≤ 上限 */
export function rangeValid(r: { lowerLimit: number | null; target: number | null; upperLimit: number | null }) {
  const { lowerLimit: lo, target: t, upperLimit: hi } = r
  return (lo === null || hi === null || lo <= hi) && (t === null || lo === null || lo <= t) && (t === null || hi === null || t <= hi)
}

/** 参与判定、但还没填上下限（期望值）的产品特性 */
export function judgeMissing(p: ProcessParam, r: ParamRow | undefined): boolean {
  if (!p.judge) return false
  if (!r) return true
  return p.dataType === 'NUMBER' ? r.lowerLimit === null && r.upperLimit === null : !r.targetText
}

// ---------- 匀浆制胶 ----------

const round4 = (n: number) => Math.round(n * 10000) / 10000

/** 非溶剂物料的加入量 % = 干料配比 × 目标固含量 ÷ 物料固含量（不填按 100） */
export function wetRatio(m: RecipeMaterial, targetSolid: number | null): number | null {
  if (m.kind === 'SOLVENT' || m.dryRatio === null || targetSolid === null) return null
  return round4((m.dryRatio * targetSolid) / (m.solidContent ?? 100))
}

/** 溶剂加入量 % = 100 − 其他物料；有物料算不出来时为空 */
export function solventRatio(materials: RecipeMaterial[], targetSolid: number | null): number | null {
  const solids = materials.filter((m) => m.kind !== 'SOLVENT')
  const wets = solids.map((m) => wetRatio(m, targetSolid))
  if (solids.length === 0 || wets.some((w) => w === null)) return null
  return round4(100 - wets.reduce((sum: number, w) => sum + w!, 0))
}

export function dryTotal(materials: RecipeMaterial[]): number {
  return round4(materials.filter((m) => m.kind !== 'SOLVENT').reduce((sum, m) => sum + (m.dryRatio ?? 0), 0))
}

export const feeds = (action: MixingAction) => action === 'FEED' || action === 'FEED_MIX'

/** 每个物料各步的投料比例合计 */
export function feedTotals(steps: MixingStep[]): Map<string, number> {
  const totals = new Map<string, number>()
  for (const s of steps) {
    if (feeds(s.action) && s.materialId && s.feedPercent !== null) {
      totals.set(s.materialId, round4((totals.get(s.materialId) ?? 0) + s.feedPercent))
    }
  }
  return totals
}

// ---------- 化成分容 ----------

export type FormationField = 'currentA' | 'voltageV' | 'durationMin' | 'cutoffVoltageV' | 'cutoffCurrentA' | 'cutoffCapacityAh'

/** 各工步类型能填的字段（温度、备注都能填） */
export function formationFields(type: FormationStepType): Set<FormationField> {
  switch (type) {
    case 'REST':
      return new Set(['durationMin'])
    case 'CC_CHARGE':
    case 'CC_DISCHARGE':
      return new Set(['currentA', 'durationMin', 'cutoffVoltageV', 'cutoffCapacityAh'])
    case 'CV_CHARGE':
      return new Set(['voltageV', 'durationMin', 'cutoffCurrentA', 'cutoffCapacityAh'])
    case 'CCCV_CHARGE':
      return new Set(['currentA', 'voltageV', 'durationMin', 'cutoffCurrentA', 'cutoffCapacityAh'])
  }
}

/** 工步缺的必填内容：静置要时间；充放电要电流 / 电压，还要至少一个截止条件 */
export function formationComplete(s: FormationStep): boolean {
  const cut = s.durationMin !== null || s.cutoffCapacityAh !== null
  switch (s.stepType) {
    case 'REST':
      return s.durationMin !== null
    case 'CC_CHARGE':
    case 'CC_DISCHARGE':
      return s.currentA !== null && (cut || s.cutoffVoltageV !== null)
    case 'CV_CHARGE':
      return s.voltageV !== null && (cut || s.cutoffCurrentA !== null)
    case 'CCCV_CHARGE':
      return s.currentA !== null && s.voltageV !== null && (cut || s.cutoffCurrentA !== null)
  }
}

/** 换了工步类型：清掉用不到的字段 */
export function clearFormation(s: FormationStep) {
  const allowed = formationFields(s.stepType)
  for (const f of ['currentA', 'voltageV', 'durationMin', 'cutoffVoltageV', 'cutoffCurrentA', 'cutoffCapacityAh'] as const) {
    if (!allowed.has(f)) s[f] = null
  }
  if (s.stepType !== 'CC_DISCHARGE') s.capacityStep = false
}

export function mixingComplete(s: MixingStep): boolean {
  if (s.action === 'FEED') return !!s.materialId && s.feedPercent !== null
  if (s.action === 'FEED_MIX') return !!s.materialId && s.feedPercent !== null && s.durationMin !== null
  return s.durationMin !== null
}

export function newMixingStep(action: MixingAction = 'FEED'): MixingStep {
  return {
    action,
    materialId: null,
    feedPercent: feeds(action) ? 100 : null,
    feedTolerance: null,
    durationMin: null,
    durationTol: null,
    revolutionRpm: null,
    revolutionTol: null,
    dispersionRpm: null,
    dispersionTol: null,
    temperatureC: null,
    temperatureTol: null,
    vacuumKpa: null,
    vacuumTol: null,
    remark: null,
  }
}

export function newFormationStep(stepType: FormationStepType = 'REST'): FormationStep {
  return {
    stepType,
    currentA: null,
    voltageV: null,
    durationMin: null,
    cutoffVoltageV: null,
    cutoffCurrentA: null,
    cutoffCapacityAh: null,
    temperatureC: null,
    capacityStep: false,
    remark: null,
  }
}

/** 今天（YYYY-MM-DD） */
export function today() {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}
