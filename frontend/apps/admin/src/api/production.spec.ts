import { describe, expect, it } from 'vitest'
import { operationName, replacedBy, type EquipmentActivationView } from './production'

function row(id: string, batchId: string | null): EquipmentActivationView {
  return {
    equipmentId: id,
    code: `EQ${id}`,
    name: null,
    lines: [],
    operations: [],
    activation:
      batchId === null
        ? null
        : {
            id: `A${id}`,
            batchId,
            batchCode: `B${batchId}`,
            batchStatus: 'RELEASED',
            orderCode: null,
            productCode: null,
            productName: null,
            workOrderCode: null,
            operation: { id: '1', code: 'OP1', names: {} },
            line: { id: '1', code: 'L1', name: null },
            remark: null,
            startedBy: 'u',
            startedAt: '2026-11-25T08:00:00Z',
          },
  }
}

describe('production', () => {
  it('工序名称按当前语言，没有就用中文，再没有用编码', () => {
    expect(operationName({ code: 'OP1', names: { 'zh-CN': '卷绕', 'en-US': 'Winding' } }, 'en-US')).toBe('Winding')
    expect(operationName({ code: 'OP1', names: { 'zh-CN': '卷绕' } }, 'en-US')).toBe('卷绕')
    expect(operationName({ code: 'OP1', names: {} }, 'en-US')).toBe('OP1')
  })

  it('激活会被顶替的设备：已经在做别的批次的', () => {
    const rows = [row('1', null), row('2', '10'), row('3', '20')]
    expect(replacedBy(rows, '10').map((r) => r.equipmentId)).toEqual(['3'])
    expect(replacedBy(rows, null).map((r) => r.equipmentId)).toEqual(['2', '3'])
  })
})
