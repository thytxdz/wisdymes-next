import { describe, expect, it } from 'vitest'
import { formatQty, needsReason, openQty, parseStockImport, SCOPE_TYPE } from './lineSideModel'

describe('lineSideModel', () => {
  it('入口和单据类型对应', () => {
    expect(SCOPE_TYPE.pick).toBe('PICK')
    expect(SCOPE_TYPE.supplement).toBe('SUPPLEMENT')
    expect(SCOPE_TYPE.return).toBe('RETURN')
  })

  it('补料、退料要原因，领料不要', () => {
    expect(needsReason('PICK')).toBe(false)
    expect(needsReason('SUPPLEMENT')).toBe(true)
    expect(needsReason('RETURN')).toBe(true)
  })

  it('数量显示去掉末尾的 0', () => {
    expect(formatQty(1.5)).toBe('1.5')
    expect(formatQty(2)).toBe('2')
    expect(formatQty(0.1 + 0.2)).toBe('0.3')
    expect(formatQty(null)).toBe('')
  })

  it('还能收多少', () => {
    expect(openQty({ requestQty: 1.5, receivedQty: 1 })).toBe(0.5)
    expect(openQty({ requestQty: 1, receivedQty: 1 })).toBe(0)
  })

  it('期初导入：跳过表头和空行', () => {
    const text = '线边库\t物料\t批次\t数量\t供应商批次\t有效期\nLS1\tM1\tL1\t1,000\tS1\t2027-01-31\n\t\t\t\t\t\nLS1\tM2\tL2\t5\n'
    const rows = parseStockImport(text)
    expect(rows).toHaveLength(2)
    expect(rows[0]).toEqual({
      warehouseCode: 'LS1',
      materialCode: 'M1',
      lotNo: 'L1',
      quantity: '1,000',
      supplierLot: 'S1',
      expiryDate: '2027-01-31',
    })
    expect(rows[1]!.supplierLot).toBe('')
  })

  it('期初导入：没有表头时第一行也是数据', () => {
    expect(parseStockImport('LS1\tM1\tL1\t3')).toHaveLength(1)
  })
})
