import { describe, expect, it } from 'vitest'
import { judge, limitText } from './eqModel'

describe('设备运维：数值项判定和范围文字', () => {
  const number = { valueType: 'NUMBER' as const, lowerLimit: 10, upperLimit: 12, unit: 'N' }

  it('数值项在上下限之内（含边界）合格，超出不合格，没填为空', () => {
    expect(judge(number, { valueNumber: 10 })).toBe('PASS')
    expect(judge(number, { valueNumber: 12 })).toBe('PASS')
    expect(judge(number, { valueNumber: 12.5 })).toBe('FAIL')
    expect(judge(number, { valueNumber: null })).toBeNull()
  })

  it('只有下限或上限时只检查一边', () => {
    expect(judge({ ...number, upperLimit: null }, { valueNumber: 100 })).toBe('PASS')
    expect(judge({ ...number, lowerLimit: null }, { valueNumber: -5 })).toBe('PASS')
  })

  it('合格判断项按选择判定', () => {
    const check = { valueType: 'CHECK' as const, lowerLimit: null, upperLimit: null }
    expect(judge(check, { valueCheck: true })).toBe('PASS')
    expect(judge(check, { valueCheck: false })).toBe('FAIL')
    expect(judge(check, {})).toBeNull()
  })

  it('范围文字', () => {
    expect(limitText(number)).toBe('10 ~ 12 N')
    expect(limitText({ ...number, upperLimit: null })).toBe('≥ 10 N')
    expect(limitText({ lowerLimit: null, upperLimit: null, unit: null })).toBe('')
  })
})
