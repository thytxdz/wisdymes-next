import { describe, expect, it } from 'vitest'
import type { ProcessParam, RecipeMaterial } from '@/api/process'
import {
  clearFormation,
  dryTotal,
  feedTotals,
  formationComplete,
  judgeMissing,
  newFormationStep,
  newMixingStep,
  paramRows,
  rangeValid,
  rowFilled,
  solventRatio,
  wetRatio,
} from './processModel'

const param = (id: string, paramType: ProcessParam['paramType'], extra: Partial<ProcessParam> = {}): ProcessParam => ({
  id,
  operationId: 'op',
  paramType,
  code: id,
  names: {},
  dataType: 'NUMBER',
  unit: null,
  decimals: null,
  judge: false,
  collectMode: null,
  settingCode: null,
  special: false,
  ...extra,
})

const mat = (kind: RecipeMaterial['kind'], dryRatio: number | null, solidContent: number | null = null): RecipeMaterial => ({
  materialId: `${kind}-${dryRatio}`,
  kind,
  dryRatio,
  solidContent,
  remark: null,
})

describe('参数行', () => {
  it('按类型取这道工序的参数，设定在过程特性前面', () => {
    const params = [param('a', 'PROCESS'), param('b', 'PRODUCT'), param('c', 'SETTING')]
    const rows = paramRows(params, 'op', ['SETTING', 'PROCESS'], new Map([['a', { lowerLimit: 5 }]]))
    expect(rows.map((r) => r.paramId)).toEqual(['c', 'a'])
    expect(rows[1]!.lowerLimit).toBe(5)
  })

  it('什么都没填的设定参数行不算填了', () => {
    const [row] = paramRows([param('c', 'SETTING')], 'op', ['SETTING'], new Map())
    expect(rowFilled(row!)).toBe(false)
    row!.upperLimit = 3
    expect(rowFilled(row!)).toBe(true)
  })

  it('下限 ≤ 标准值 ≤ 上限；判定参数要有上限或下限', () => {
    expect(rangeValid({ lowerLimit: 1, target: 2, upperLimit: 3 })).toBe(true)
    expect(rangeValid({ lowerLimit: 3, target: null, upperLimit: 1 })).toBe(false)
    expect(rangeValid({ lowerLimit: null, target: 5, upperLimit: 4 })).toBe(false)
    const judge = param('j', 'PRODUCT', { judge: true })
    expect(judgeMissing(judge, undefined)).toBe(true)
    expect(judgeMissing(judge, { ...paramRows([judge], 'op', ['PRODUCT'], new Map())[0]!, target: 3 })).toBe(true)
    expect(judgeMissing(judge, { ...paramRows([judge], 'op', ['PRODUCT'], new Map())[0]!, upperLimit: 3 })).toBe(false)
    const look = param('l', 'PRODUCT', { judge: true, dataType: 'BOOLEAN' })
    expect(judgeMissing(look, { ...paramRows([look], 'op', ['PRODUCT'], new Map())[0]!, targetText: 'true' })).toBe(false)
  })
})

describe('匀浆制胶', () => {
  it('按目标固含量算加入量，溶剂是剩下的', () => {
    // NCM 96、炭黑 2、胶液（固含量 8%）折干 2，目标固含量 70% → 67.2、1.4、17.5，溶剂 13.9
    const materials = [mat('ACTIVE', 96), mat('CONDUCTIVE', 2), mat('GLUE', 2, 8), mat('SOLVENT', null)]
    expect(materials.map((m) => wetRatio(m, 70))).toEqual([67.2, 1.4, 17.5, null])
    expect(solventRatio(materials, 70)).toBe(13.9)
    expect(dryTotal(materials)).toBe(100)
    expect(solventRatio(materials, null)).toBeNull()
    expect(solventRatio([mat('ACTIVE', null)], 70)).toBeNull()
  })

  it('投料比例按物料合计，只算投料工步', () => {
    const a = { ...newMixingStep('FEED'), materialId: 'x', feedPercent: 60 }
    const b = { ...newMixingStep('FEED_MIX'), materialId: 'x', feedPercent: 40 }
    const c = { ...newMixingStep('MIX'), materialId: 'x', feedPercent: 10 }
    expect(feedTotals([a, b, c]).get('x')).toBe(100)
  })
})

describe('化成分容', () => {
  it('换类型时清掉用不到的字段', () => {
    const s = { ...newFormationStep('CC_DISCHARGE'), currentA: 14, cutoffVoltageV: 2.8, capacityStep: true }
    s.stepType = 'REST'
    clearFormation(s)
    expect(s.currentA).toBeNull()
    expect(s.cutoffVoltageV).toBeNull()
    expect(s.capacityStep).toBe(false)
  })

  it('充放电要有至少一个截止条件', () => {
    expect(formationComplete({ ...newFormationStep('CC_CHARGE'), currentA: 14 })).toBe(false)
    expect(formationComplete({ ...newFormationStep('CC_CHARGE'), currentA: 14, cutoffVoltageV: 4.2 })).toBe(true)
    expect(formationComplete({ ...newFormationStep('CCCV_CHARGE'), currentA: 14, voltageV: 4.2, cutoffCurrentA: 1 })).toBe(true)
    expect(formationComplete(newFormationStep('REST'))).toBe(false)
  })
})
