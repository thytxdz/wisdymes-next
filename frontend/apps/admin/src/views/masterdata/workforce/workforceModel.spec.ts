import { describe, expect, it } from 'vitest'
import {
  addDays,
  mondayOf,
  parseBreaks,
  parsePastedEmployees,
  parsePastedRoster,
  segments,
  spanMinutes,
  stepIndex,
} from './workforceModel'

describe('班次时间', () => {
  it('跨零点的班次时长和时间轴：夜班拆成两段', () => {
    expect(spanMinutes('08:00', '20:00')).toBe(720)
    expect(spanMinutes('20:00', '08:00')).toBe(720)
    expect(segments('08:00', '20:00')).toEqual([{ left: (480 / 1440) * 100, width: 50 }])
    const night = segments('20:00:00', '08:00:00')
    expect(night).toHaveLength(2)
    expect(night[1]).toEqual({ left: 0, width: (480 / 1440) * 100 })
  })

  it('休息时段的写法：逗号或空格分隔，横线可以写成 ~，格式不对整体不认', () => {
    expect(parseBreaks('12:00-12:30， 0:00~0:30')).toEqual([
      { startTime: '12:00', endTime: '12:30' },
      { startTime: '00:00', endTime: '00:30' },
    ])
    expect(parseBreaks('')).toEqual([])
    expect(parseBreaks('12:00')).toBeNull()
    expect(parseBreaks('25:00-26:00')).toBeNull()
  })
})

describe('轮换规则', () => {
  it('按周轮换：第 1 周第 1 步、第 2 周第 2 步，循环；开始日期以前不算', () => {
    expect(stepIndex('2026-11-02', 'WEEK', 2, '2026-11-02')).toBe(0)
    expect(stepIndex('2026-11-02', 'WEEK', 2, '2026-11-08')).toBe(0)
    expect(stepIndex('2026-11-02', 'WEEK', 2, '2026-11-09')).toBe(1)
    expect(stepIndex('2026-11-02', 'WEEK', 2, '2026-11-16')).toBe(0)
    expect(stepIndex('2026-11-02', 'DAY', 4, '2026-11-07')).toBe(1)
    expect(stepIndex('2026-11-02', 'DAY', 4, '2026-11-01')).toBeNull()
  })

  it('日期计算：加天数、本周一', () => {
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01')
    expect(mondayOf('2026-11-22')).toBe('2026-11-16')
    expect(mondayOf('2026-11-16')).toBe('2026-11-16')
  })
})

describe('从 Excel 粘贴', () => {
  it('人员：有表头时跳过，按列的位置对应字段', () => {
    const rows = parsePastedEmployees('工号\t姓名\t工牌\nE001\t张三\tC01\nE002\t李四\n')
    expect(rows).toHaveLength(2)
    expect(rows[0]).toMatchObject({ employeeNo: 'E001', name: '张三', badgeNo: 'C01', team: '' })
    expect(rows[1]!.name).toBe('李四')
  })

  it('排班：三列格式', () => {
    expect(parsePastedRoster('E001\t2026/11/3\t匀涂白班\nE002\t2026-11-03\t休息')).toEqual([
      { employeeNo: 'E001', date: '2026-11-03', team: '匀涂白班' },
      { employeeNo: 'E002', date: '2026-11-03', team: '休息' },
    ])
  })

  it('排班：排班表格式（表头是日期，中间可以有姓名列，空格子不导入）', () => {
    const text = '工号\t姓名\t2026-11-02\t2026-11-03\nE001\t张三\tYT-D\t\nE002\t李四\t休息\tYT-N'
    expect(parsePastedRoster(text)).toEqual([
      { employeeNo: 'E001', date: '2026-11-02', team: 'YT-D' },
      { employeeNo: 'E002', date: '2026-11-02', team: '休息' },
      { employeeNo: 'E002', date: '2026-11-03', team: 'YT-N' },
    ])
  })
})
