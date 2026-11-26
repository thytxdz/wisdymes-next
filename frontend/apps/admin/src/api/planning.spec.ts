import { describe, expect, it } from 'vitest'
import { batchActions, qty } from './planning'

describe('planning', () => {
  it('批次在每个状态下能做的动作', () => {
    expect(batchActions('DRAFT')).toEqual(['release'])
    expect(batchActions('RELEASED')).toEqual(['withdraw', 'pause', 'complete'])
    expect(batchActions('IN_PROGRESS')).toEqual(['pause', 'complete'])
    expect(batchActions('PAUSED')).toEqual(['resume', 'complete'])
    expect(batchActions('COMPLETED')).toEqual([])
  })

  it('数量显示去掉多余的 0', () => {
    expect(qty('2040.816327')).toMatch(/2,?040\.816/)
    expect(qty(null)).toBe('')
    expect(qty('100.000000')).toBe('100')
  })
})
