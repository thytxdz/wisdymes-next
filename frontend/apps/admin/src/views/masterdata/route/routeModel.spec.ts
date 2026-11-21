import { describe, expect, it } from 'vitest'
import type { OperationChoice } from '@/api/route'
import { layout } from './routeLayout'
import {
  canAddNg,
  cleanReferences,
  fromView,
  insertError,
  limitError,
  newLimit,
  stepDistance,
  toLimitInputs,
  liveGaps,
  newBranch,
  newStep,
  noCommonOperations,
  nextChoices,
  removeBranch,
  removeStep,
  stepError,
  returnChoices,
  toInputs,
  type EditBranch,
} from './routeModel'

const op = (
  id: string,
  polarity: OperationChoice['polarity'] = 'NONE',
  judgeable = false,
  lineIds: string[] = [],
): OperationChoice => ({
  id,
  code: id,
  names: { 'zh-CN': id },
  polarity,
  areaName: null,
  status: 'ACTIVE',
  judgeable,
  lineIds,
})
const OPS = [
  op('CCOAT', 'CATHODE', false, ['EL']),
  op('CPRESS', 'CATHODE', false, ['EL']),
  op('ACOAT', 'ANODE', false, ['EL']),
  op('WIND', 'NONE', false, ['AS']),
  op('OCV', 'NONE', true, ['FM']),
  op('SORT', 'NONE', false, ['FM']),
  op('RECHG'),
]
const ops = new Map(OPS.map((o) => [o.id, o]))
const steps = (...ids: string[]) => ids.map(newStep)

/** 正极段、负极段合并到装配段（卷绕），接化成段（OCV → 分选）；OCV 的 NG 分支：补电 → 回到 OCV */
function yRoute(): EditBranch[] {
  const formation = newBranch('SEGMENT', { lineIds: ['FM'], steps: steps('OCV', 'SORT') })
  const assembly = newBranch('SEGMENT', { lineIds: ['AS'], nextKey: formation.key, steps: steps('WIND') })
  return [
    newBranch('SEGMENT', { lineIds: ['EL'], nextKey: assembly.key, outputMaterialId: 'CROLL', steps: steps('CCOAT') }),
    newBranch('SEGMENT', { lineIds: ['EL'], nextKey: assembly.key, outputMaterialId: 'AROLL', steps: steps('ACOAT') }),
    assembly,
    formation,
    newBranch('NG', { targetOperationId: 'OCV', endType: 'RETURN', returnOperationId: 'OCV', steps: steps('RECHG') }),
  ]
}

describe('routeModel', () => {
  it('同一道工序只能出现一次；一段里不能同时有正极和负极的工序', () => {
    const branches = yRoute()
    expect(insertError(branches, branches[2]!, op('OCV'), ops)).toBe('route.error.duplicated')
    expect(insertError(branches, branches[0]!, op('NEW', 'ANODE'), ops)).toBe('route.error.polarity')
    expect(insertError(branches, branches[0]!, op('NEW', 'NONE'), ops)).toBeNull()
    expect(insertError(branches, branches[0]!, op('NEW', 'CATHODE'), ops)).toBeNull()
    // 装配段有正极段、负极段流入，放不进带极性的工序
    expect(insertError(branches, branches[2]!, op('NEW', 'ANODE'), ops)).toBe('route.error.neighbourPolarity')
    expect(insertError(branches, branches[3]!, op('NEW', 'ANODE'), ops)).toBeNull()
  })

  it('下一段只能选别的段，不能成环、正负极不能互相流入；删掉一段时流向它的段变成最后一段', () => {
    const branches = yRoute()
    const [cathode, , assembly, formation] = branches
    // 化成段不能流向装配段（装配段已经流向化成段），也不能流向正极段（正极段 → 装配段 → 化成段）
    expect(nextChoices(branches, formation!, ops).map((b) => b.key)).toEqual([])
    // 正极段不能流向负极段
    expect(nextChoices(branches, cathode!, ops).map((b) => b.key)).toEqual([assembly!.key, formation!.key])
    const removed = removeBranch(branches, assembly!.key)
    expect(removed.filter((b) => b.kind === 'SEGMENT').map((b) => b.nextKey)).toEqual([null, null, null])
  })

  it('步骤字段：最短加工时长不大于最长；单位和折算系数一起填；先有在制品主单位', () => {
    const s = newStep('X')
    expect(stepError(s)).toBeNull()
    s.minProcessHours = 48
    s.maxProcessHours = 24
    expect(stepError(s)).toBe('route.stepError.processRange')
    s.maxProcessHours = 72
    s.finishedUnit = 'pcs'
    expect(stepError(s)).toBe('route.stepError.factorPair')
    s.finishedFactor = 8.5
    expect(stepError(s)).toBe('route.stepError.wipUnitFirst')
    s.wipUnit = 'm'
    expect(stepError(s)).toBeNull()
  })

  it('删掉一步时清理引用：NG 来源没了就删分支', () => {
    let branches = yRoute()
    branches = removeStep(branches, 'OCV')
    expect(branches.some((b) => b.kind === 'NG')).toBe(false)
  })

  it('只有能判定、还没有 NG 分支、在段里的步骤能拉 NG 分支', () => {
    const branches = yRoute()
    expect(canAddNg(branches, 'OCV', ops.get('OCV'))).toBe(false)
    expect(canAddNg(branches, 'SORT', op('SORT', 'NONE', true))).toBe(true)
    expect(canAddNg(branches, 'WIND', ops.get('WIND'))).toBe(false)
    expect(canAddNg(branches, 'RECHG', op('RECHG', 'NONE', true))).toBe(false)
  })

  it('NG 分支的返回点只能是同一段上不晚于来源的步骤，不合法就改成待处置', () => {
    const branches = yRoute()
    const ng = branches[4]!
    expect(returnChoices(branches, ng)).toEqual(['OCV'])
    ng.returnOperationId = 'WIND'
    const cleaned = cleanReferences(branches)
    expect(cleaned[4]!.endType).toBe('HOLD')
    expect(cleaned[4]!.returnOperationId).toBeNull()
  })

  it('选了多条产线但没有共同工序时提示（工序面板按交集筛选）', () => {
    const all = [...ops.values()]
    const lineOf = (code: string) => ops.get(code)!.lineIds
    expect(noCommonOperations(all, [lineOf('CCOAT')[0]!])).toBe(false)
    expect(noCommonOperations(all, [lineOf('CCOAT')[0]!, lineOf('WIND')[0]!])).toBe(true)
  })

  it('没有工位：按段的产线检查，NG 分支按来源段的产线', () => {
    const gaps = liveGaps(yRoute(), ops)
    expect([...gaps.keys()]).toEqual(['RECHG'])
    expect(gaps.get('RECHG')).toEqual(['FM'])
  })

  it('提交时下一段换成下标、等待时间按分钟；读回来下标换回段', () => {
    const branches = yRoute()
    branches[3]!.steps[1]!.safeTransferHours = 24
    branches[3]!.steps[1]!.maxProcessHours = 1.5
    const inputs = toInputs(branches)
    expect(inputs.map((b) => b.next)).toEqual([2, 2, 3, undefined, undefined])
    expect(inputs[3]!.steps[1]!.safeTransferMinutes).toBe(1440)
    expect(inputs[3]!.steps[1]!.maxProcessSeconds).toBe(5400)
    expect(inputs[3]!.steps[1]!.wipUnit).toBeUndefined()
    expect(inputs[0]!.endType).toBeUndefined()
    expect(inputs[4]!.lineIds).toEqual([])

    const view = inputs.map((b, i) => ({
      id: String(i),
      kind: b.kind,
      sortOrder: i,
      outputMaterialId: b.outputMaterialId ?? null,
      outputMaterialCode: null,
      outputMaterialName: null,
      next: b.next ?? null,
      targetOperationId: b.targetOperationId ?? null,
      endType: b.endType ?? null,
      returnOperationId: b.returnOperationId ?? null,
      lines: (b.lineIds ?? []).map((id) => ({ id, code: id, name: null, status: 'ACTIVE' as const })),
      steps: [],
    }))
    const back = fromView(view)
    expect(back[0]!.nextKey).toBe(back[2]!.key)
    expect(back[2]!.nextKey).toBe(back[3]!.key)
    expect(back[3]!.nextKey).toBeNull()
  })
})

describe('routeLayout', () => {
  const texts = {
    ok: 'OK',
    ng: 'NG',
    loops: (n: number) => `max ${n}`,
    transfer: (h: number) => `<=${h}h`,
    product: 'CELL',
    hold: 'HOLD',
  }

  it('Y 型：两段合并到装配段，一上一下排在它左边；接续的化成段同一行；NG 分支在最下面', () => {
    const { nodes, edges } = layout(yRoute(), ops, new Set(['RECHG']), (id) => id ?? '', texts)
    const at = (id: string) => nodes.find((n) => n.id === id)!.position
    expect(at('WIND').y).toBe(at('OCV').y)
    expect(at('WIND').x).toBeLessThan(at('OCV').x)
    expect(at('CCOAT').y).toBeLessThan(at('WIND').y)
    expect(at('ACOAT').y).toBeGreaterThan(at('WIND').y)
    expect(at('CCOAT').x).toBe(at('ACOAT').x)
    expect(at('CCOAT').x).toBeLessThan(at('WIND').x)
    expect(at('RECHG').y).toBeGreaterThan(at('ACOAT').y)
    expect(at('RECHG').x).toBe(at('OCV').x)
    // 每段、每条 NG 分支一条泳道；只有一个最后一段，接"产出"
    expect(nodes.filter((n) => n.type === 'lane')).toHaveLength(5)
    expect(nodes.some((n) => n.id === 'terminal-output')).toBe(true)

    const edge = (from: string, to: string) => edges.find((e) => e.source === from && e.target === to)!
    expect(edge('CCOAT', 'WIND').label).toBe('CROLL')
    expect(edge('CCOAT', 'WIND').class).toContain('route-edge-feed')
    expect(edge('WIND', 'OCV').class).toContain('route-edge-normal')
    expect(edge('OCV', 'SORT').label).toBe('OK')
    expect(edge('OCV', 'RECHG').label).toBe('NG')
    expect(edge('RECHG', 'OCV').class).toContain('route-edge-back')
    expect(nodes.find((n) => n.id === 'RECHG')!.data.gap).toBe(true)
  })

  it('空的段显示占位；还没汇到一起时上下叠放、不接产出；NG 分支待处置时接一个待处置节点', () => {
    const branches = [
      newBranch('SEGMENT', { steps: steps('OCV') }),
      newBranch('SEGMENT'),
      newBranch('NG', { targetOperationId: 'OCV', endType: 'HOLD' }),
    ]
    const { nodes, edges } = layout(branches, ops, new Set(), () => '', texts)
    expect(nodes.filter((n) => n.type === 'placeholder')).toHaveLength(2)
    expect(nodes.some((n) => n.id === 'terminal-output')).toBe(false)
    const ph = nodes.find((n) => n.id === `ph-${branches[1]!.key}`)!
    expect(ph.position.y).toBeGreaterThan(nodes.find((n) => n.id === 'OCV')!.position.y)
    const hold = nodes.find((n) => n.type === 'terminal' && n.id.startsWith('terminal-hold'))!
    expect(edges.some((e) => e.target === hold.id)).toBe(true)
  })

  it('跨工序时间限制：结束在起始后面、不相邻、不能用 NG 分支里的步骤', () => {
    const branches = yRoute()
    // 正极涂布 → 卷绕 → OCV → 分选
    expect(stepDistance(branches, 'CCOAT', 'WIND')).toBe(1)
    expect(stepDistance(branches, 'CCOAT', 'SORT')).toBe(3)
    expect(stepDistance(branches, 'OCV', 'SORT')).toBe(1)
    expect(stepDistance(branches, 'SORT', 'OCV')).toBe(-1)
    expect(stepDistance(branches, 'CCOAT', 'ACOAT')).toBe(-1)

    const check = (from: string | null, to: string | null, min: number | null, max: number | null) =>
      limitError(branches, [newLimit({ fromOperationId: from, toOperationId: to, minHours: min, maxHours: max })], 0)
    expect(check('WIND', 'SORT', null, 360)).toBeNull()
    expect(check('WIND', null, null, 360)).toBe('route.limit.error.incomplete')
    expect(check('WIND', 'RECHG', null, 360)).toBe('route.limit.error.step')
    expect(check('WIND', 'SORT', null, null)).toBe('route.limit.error.value')
    expect(check('WIND', 'SORT', 10, 5)).toBe('route.limit.error.range')
    expect(check('SORT', 'WIND', null, 5)).toBe('route.limit.error.order')
    expect(check('OCV', 'SORT', null, 5)).toBe('route.limit.error.adjacent')

    const twice = [
      newLimit({ fromOperationId: 'WIND', toOperationId: 'SORT', maxHours: 1 }),
      newLimit({ fromOperationId: 'WIND', toOperationId: 'SORT', minHours: 1 }),
    ]
    expect(limitError(branches, twice, 0)).toBeNull()
    expect(limitError(branches, twice, 1)).toBe('route.limit.error.duplicated')
    // 小时换成分钟保存
    expect(toLimitInputs(twice)[0]).toMatchObject({ fromOperationId: 'WIND', maxMinutes: 60, minMinutes: undefined })
  })
})
