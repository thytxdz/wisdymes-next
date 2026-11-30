import { describe, expect, it } from 'vitest'
import { formatSeconds, isAvailabilityLoss, isoDate, segmentBox } from './downtimeModel'

describe('downtimeModel', () => {
  it('时长文字', () => {
    expect(formatSeconds(125)).toBe('2:05')
    expect(formatSeconds(3725)).toBe('1:02:05')
    expect(formatSeconds(-3)).toBe('0:00')
  })

  it('计划停机和短停不算可用率损失，没选原因的算', () => {
    expect(isAvailabilityLoss('PLANNED')).toBe(false)
    expect(isAvailabilityLoss('MINOR_STOP')).toBe(false)
    expect(isAvailabilityLoss('FAULT')).toBe(true)
    expect(isAvailabilityLoss(null)).toBe(true)
  })

  it('时间线的一段截到当天', () => {
    const day = new Date(2026, 10, 29)
    const box = segmentBox(new Date(2026, 10, 28, 18).toISOString(), new Date(2026, 10, 29, 6).toISOString(), day)
    expect(box.left).toBe(0)
    expect(box.width).toBeCloseTo(25)
    const open = segmentBox(new Date(2026, 10, 29, 12).toISOString(), null, day, new Date(2026, 10, 29, 18).getTime())
    expect(open.left).toBeCloseTo(50)
    expect(open.width).toBeCloseTo(25)
    expect(isoDate(day)).toBe('2026-11-29')
  })
})
