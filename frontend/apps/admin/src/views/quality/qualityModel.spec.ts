import { describe, expect, it } from 'vitest'
import { commonActions, needsReason, parseCodes, stateTag } from './qualityModel'

describe('qualityModel', () => {
  it('解析粘贴的条码：多种分隔符、去重、保持顺序', () => {
    expect(parseCodes('C1\nC2, C3\tC1；C4  \n\n')).toEqual(['C1', 'C2', 'C3', 'C4'])
    expect(parseCodes('   ')).toEqual([])
  })

  it('几个在制品共同能用的处置方式', () => {
    expect(commonActions([])).toEqual([])
    expect(
      commonActions([
        { actions: ['REWORK', 'RETEST', 'CONCESSION', 'SCRAP'] },
        { actions: ['SCRAP', 'REWORK', 'RETEST'] },
      ]),
    ).toEqual(['REWORK', 'RETEST', 'SCRAP'])
    expect(commonActions([{ actions: [] }, { actions: ['SCRAP'] }])).toEqual([])
  })

  it('让步和报废要选原因', () => {
    expect(needsReason('CONCESSION')).toBe(true)
    expect(needsReason('SCRAP')).toBe(true)
    expect(needsReason('REWORK')).toBe(false)
    expect(needsReason(null)).toBe(false)
  })

  it('状态颜色', () => {
    expect(stateTag('HOLD_NG')).toBe('danger')
    expect(stateTag('BLOCKED')).toBe('danger')
    expect(stateTag('unknown')).toBe('info')
    expect(stateTag(null)).toBe('info')
  })
})
