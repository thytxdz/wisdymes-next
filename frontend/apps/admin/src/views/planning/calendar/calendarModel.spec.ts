import { describe, expect, it } from 'vitest'
import { addDays, hours, monthGrid, shiftMonth, weekday } from './calendarModel'

describe('calendarModel', () => {
  it('月历从周一开始、到周日结束，补齐整周', () => {
    // 2030 年 1 月 1 日是周二，31 日是周四
    const grid = monthGrid('2030-01')
    expect(grid.from).toBe('2029-12-31')
    expect(grid.to).toBe('2030-02-03')
    expect(grid.days).toHaveLength(35)
    expect(weekday(grid.from)).toBe(1)
    expect(weekday(grid.to)).toBe(7)
  })

  it('跨年换月和日期加减', () => {
    expect(shiftMonth('2030-01', -1)).toBe('2029-12')
    expect(shiftMonth('2029-12', 1)).toBe('2030-01')
    expect(addDays('2030-02-28', 1)).toBe('2030-03-01')
    expect(weekday('2030-01-13')).toBe(7)
  })

  it('分钟换成小时', () => {
    expect(hours(450)).toBe('7.5')
    expect(hours(690)).toBe('11.5')
    expect(hours(0)).toBe('0')
  })
})
