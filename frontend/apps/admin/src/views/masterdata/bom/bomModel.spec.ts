import { describe, expect, it } from 'vitest'
import type { MaterialOption, OperationOption, UnitOption } from '@/api/bom'
import {
  convertibleUnits,
  defaultUnit,
  fromView,
  itemErrors,
  newAlternate,
  newItem,
  operationChoiceGroups,
  standardQuantity,
  toInputs,
  treeRows,
} from './bomModel'

const units: UnitOption[] = [
  { code: 'kg', names: {}, category: 'MASS', status: 'ACTIVE' },
  { code: 'g', names: {}, category: 'MASS', status: 'ACTIVE' },
  { code: 't', names: {}, category: 'MASS', status: 'DRAFT' },
  { code: 'm', names: {}, category: 'LENGTH', status: 'ACTIVE' },
  { code: 'roll', names: {}, category: 'PACKAGE', status: 'ACTIVE' },
  { code: 'box', names: {}, category: 'PACKAGE', status: 'ACTIVE' },
]

const material = (patch: Partial<MaterialOption>): MaterialOption => ({
  id: '1',
  code: 'M1',
  name: null,
  spec: null,
  type: 'PURCHASED',
  status: 'ACTIVE',
  unit: 'kg',
  bomUnit: null,
  extraUnits: [],
  ...patch,
})

describe('standardQuantity', () => {
  it('理论用量 ÷ (1 − 工艺损耗率) ÷ (1 − 生产损耗率)，保留 6 位小数', () => {
    expect(standardQuantity(0.5, 12, 3)).toBe(0.585754)
    expect(standardQuantity(20, 2, null)).toBe(20.408163)
    expect(standardQuantity(2, null, null)).toBe(2)
    expect(standardQuantity(null, 10, 10)).toBeNull()
  })
})

describe('convertibleUnits', () => {
  it('基本单位、物料自己的换算单位、同类别的启用单位；包装类没有通用换算', () => {
    expect(convertibleUnits(material({ extraUnits: ['barrel'] }), units)).toEqual(['kg', 'barrel', 'g'])
    expect(convertibleUnits(material({ unit: 'roll' }), units)).toEqual(['roll'])
    expect(convertibleUnits(material({ unit: null }), units)).toEqual([])
    expect(convertibleUnits(undefined, units)).toEqual([])
  })

  it('默认单位：BOM 默认单位，没有就用基本单位', () => {
    expect(defaultUnit(material({ bomUnit: 'g' }))).toBe('g')
    expect(defaultUnit(material({}))).toBe('kg')
  })
})

describe('items', () => {
  it('替代料默认复制主料的用量、单位和损耗', () => {
    const item = { ...newItem('op1'), materialId: '1', quantity: 2, unit: 'kg', processLoss: 5 }
    const alt = newAlternate(item)
    expect(alt).toMatchObject({ materialId: null, quantity: 2, unit: 'kg', processLoss: 5 })
  })

  it('没选物料的行和替代料不提交；备注去掉空白', () => {
    const item = { ...newItem('op1'), materialId: '1', quantity: 2, unit: 'kg', remark: '  ' }
    item.alternates = [{ ...newAlternate(item), materialId: '2' }, newAlternate(item)]
    const inputs = toInputs([item, newItem()])
    expect(inputs).toHaveLength(1)
    expect(inputs[0]!.remark).toBeNull()
    expect(inputs[0]!.alternates.map((a) => a.materialId)).toEqual(['2'])
  })

  it('同一工序 + 物料重复、替代料和主料相同时提示；同一物料在两道工序可以', () => {
    const a = { ...newItem('op1'), materialId: '1' }
    const b = { ...newItem('op2'), materialId: '1' }
    expect(itemErrors([a, b]).size).toBe(0)
    const c = { ...newItem('op1'), materialId: '1' }
    expect(itemErrors([a, c]).get(c.key)).toBe('bom.error.itemDuplicated')
    a.alternates = [{ ...newAlternate(a), materialId: '1' }]
    expect(itemErrors([a]).get(a.key)).toBe('bom.error.alternateDuplicated')
  })

  it('fromView 保留替代料的顺序', () => {
    const [item] = fromView([
      {
        lineNo: 10, operationId: 'op1', operationCode: 'OP1', operationNames: {}, operationStatus: 'ACTIVE',
        materialId: '1', materialCode: 'M1', materialName: null, materialType: 'PURCHASED', materialStatus: 'ACTIVE',
        quantity: 1, unit: 'kg', processLoss: null, operationalLoss: null, fixedLoss: 3, standardQuantity: 1,
        allowMix: true, remark: null,
        alternates: [
          { priority: 1, materialId: '2', materialCode: 'M2', materialName: null, materialStatus: 'ACTIVE', quantity: 1, unit: 'kg', processLoss: null, operationalLoss: null, fixedLoss: null, standardQuantity: 1, remark: null },
          { priority: 2, materialId: '3', materialCode: 'M3', materialName: null, materialStatus: 'ACTIVE', quantity: 1, unit: 'kg', processLoss: null, operationalLoss: null, fixedLoss: null, standardQuantity: 1, remark: null },
        ],
      },
    ])
    expect(item!.allowMix).toBe(true)
    expect(item!.fixedLoss).toBe(3)
    expect(item!.alternates.map((a) => a.materialId)).toEqual(['2', '3'])
  })
})

describe('operationChoiceGroups', () => {
  const ops: OperationOption[] = ['a', 'b', 'c', 'd'].map((id) => ({ id, code: id.toUpperCase(), names: {}, status: 'ACTIVE' }))
  const labels = { all: 'ALL', other: 'OTHER' }

  it('按流程分组；已选但不在分组里的放进"其他"', () => {
    const groups = operationChoiceGroups(
      [{ routeId: 'r1', routeLabel: 'CELL/A01', routeStatus: 'ACTIVE', operationIds: ['a', 'b'] },
        { routeId: 'r2', routeLabel: 'CELL/A02', routeStatus: 'DRAFT', operationIds: ['b'] }],
      ops,
      false,
      ['d', null],
      labels,
    )
    expect(groups.map((g) => [g.label, g.status, g.options.map((o) => o.id)])).toEqual([
      ['CELL/A01', null, ['a', 'b']],
      ['CELL/A02', 'DRAFT', ['b']],
      ['OTHER', null, ['d']],
    ])
  })

  it('没有流程或者选了"全部工序"时，加一组其余的全部工序', () => {
    expect(operationChoiceGroups([], ops, false, [], labels).map((g) => g.label)).toEqual(['ALL'])
    const groups = operationChoiceGroups(
      [{ routeId: 'r1', routeLabel: 'R', routeStatus: 'ACTIVE', operationIds: ['a'] }], ops, true, ['d'], labels)
    expect(groups.map((g) => [g.label, g.options.map((o) => o.id)])).toEqual([['R', ['a']], ['ALL', ['b', 'c', 'd']]])
  })
})

describe('treeRows', () => {
  it('每个节点有唯一的 key', () => {
    const leaf = { materialId: '2', materialCode: 'M2', materialName: null, materialType: 'PURCHASED', operationCode: null, quantity: 1, unit: 'kg', bomId: null, bomRevision: null, noBom: false, error: null, children: [] }
    const rows = treeRows([{ ...leaf, materialId: '1', children: [leaf, leaf] }, leaf])
    expect(rows.map((r) => r.key)).toEqual(['0', '1'])
    expect(rows[0]!.children.map((r) => r.key)).toEqual(['0-0', '0-1'])
  })
})
