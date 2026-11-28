import { describe, expect, it } from 'vitest'
import { adjustDelta, allowedText, consumption, dayRange, validRemaining } from './feedingModel'

describe('feedingModel', () => {
  it('下料消耗 = 现在数量 − 剩余量', () => {
    expect(consumption(30, 5)).toBe(25)
    expect(consumption(0.3, 0.1)).toBe(0.2)
    expect(consumption(30, undefined)).toBe(0)
  })

  it('剩余量不能小于 0、不能超过现在数量', () => {
    expect(validRemaining(30, 30)).toBe(true)
    expect(validRemaining(30, 31)).toBe(false)
    expect(validRemaining(30, -1)).toBe(false)
    expect(validRemaining(30, null)).toBe(true)
  })

  it('调整差额', () => {
    expect(adjustDelta({ currentQty: 40 }, 35)).toBe(-5)
    expect(adjustDelta({ currentQty: 40 }, null)).toBe(0)
  })

  it('允许的物料：没配置时显示不限，物料组带前缀', () => {
    expect(allowedText([], '组', '不限')).toBe('不限')
    expect(
      allowedText(
        [
          { materialId: '1', materialCode: 'M1', materialName: '胶', groupId: null, groupCode: null, groupName: null },
          { materialId: null, materialCode: null, materialName: null, groupId: '2', groupCode: 'RAW', groupName: '原材料' },
        ],
        '组',
        '不限',
      ),
    ).toBe('M1 胶、组 RAW')
  })

  it('日期范围：结束日期包含当天', () => {
    const r = dayRange(['2026-11-26', '2026-11-26'])
    expect(new Date(r.to!).getTime() - new Date(r.from!).getTime()).toBe(24 * 3600 * 1000)
    expect(dayRange(null)).toEqual({})
  })
})
