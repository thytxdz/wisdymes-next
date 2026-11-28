import { describe, expect, it } from 'vitest'
import { vibrationPattern } from './feedback'
import { consumption, formatQty, openQty, parseQty, tilesFor } from './model'

describe('移动端纯逻辑', () => {
  it('首页按权限显示功能', () => {
    expect(tilesFor(() => false)).toEqual([])
    expect(tilesFor((p) => p === 'production.feeding.use').map((t) => t.key)).toEqual(['feeding'])
    expect(tilesFor(() => true).map((t) => t.key)).toEqual(['feeding', 'receive'])
  })

  it('数量显示和输入', () => {
    expect(formatQty(40.5)).toBe('40.5')
    expect(formatQty(0.1 + 0.2)).toBe('0.3')
    expect(formatQty(null)).toBe('')
    expect(parseQty('')).toBeUndefined()
    expect(parseQty('12.5')).toBe(12.5)
    expect(parseQty('abc')).toBeUndefined()
  })

  it('消耗和还要收多少', () => {
    expect(consumption(30, 5)).toBe(25)
    expect(consumption(30, undefined)).toBe(0)
    expect(openQty(10, 3, 2)).toBe(5)
    expect(openQty(10, 8, 5)).toBe(0)
  })

  it('失败的震动比成功的长', () => {
    const total = (p: number[]) => p.reduce((a, b) => a + b, 0)
    expect(total(vibrationPattern('fail'))).toBeGreaterThan(total(vibrationPattern('ok')))
  })
})
