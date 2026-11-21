import { describe, expect, it } from 'vitest'
import type { MenuGroup } from '@/layouts/menu'
import { buildRows, filterRows, flatten } from './menuRows'

// 一级模块 A（下面有二级模块 A1 和页面 a2），一级模块 B（页面 b1）
const MENU = [
  {
    kind: 'group',
    key: 'A',
    title: 'A',
    children: [
      { kind: 'group', key: 'A1', title: 'A1', children: [{ kind: 'item', key: 'a11', title: 'a11', path: '/a11' }] },
      { kind: 'item', key: 'a2', title: 'a2', path: '/a2' },
    ],
  },
  { kind: 'group', key: 'B', title: 'B', children: [{ kind: 'item', key: 'b1', title: 'b1', path: '/b1' }] },
] as unknown as MenuGroup[]

const keys = (rows: { key: string; shown?: { key: string }[] }[] | undefined): unknown =>
  rows?.map((r) => (r.shown ? { [r.key]: keys(r.shown) } : r.key))

describe('filterRows', () => {
  it('没有条件：全部显示，不自动展开', () => {
    const rows = buildRows(MENU, new Map())
    const { roots, expand } = filterRows(rows, null)
    expect(keys(roots)).toEqual([{ A: [{ A1: ['a11'] }, 'a2'] }, { B: ['b1'] }])
    expect(expand.size).toBe(0)
  })

  it('页面符合条件：只显示它和它的上级模块，上级模块展开', () => {
    const rows = buildRows(MENU, new Map())
    const { roots, expand } = filterRows(rows, (r) => r.key === 'a11')
    expect(keys(roots)).toEqual([{ A: [{ A1: ['a11'] }] }])
    expect([...expand]).toEqual(['A1', 'A'])
  })

  it('模块符合条件：下面的内容全部显示；再清空条件恢复全部', () => {
    const rows = buildRows(MENU, new Map())
    expect(keys(filterRows(rows, (r) => r.key === 'A1').roots)).toEqual([{ A: [{ A1: ['a11'] }] }])
    expect(keys(filterRows(rows, null).roots)).toEqual([{ A: [{ A1: ['a11'] }, 'a2'] }, { B: ['b1'] }])
  })

  it('筛选不复制行：在筛选结果里改的值就是原来的行', () => {
    const rows = buildRows(MENU, new Map())
    const { roots } = filterRows(rows, (r) => r.key === 'b1')
    roots[0]!.shown![0]!.zh = '改过'
    expect(flatten(rows).find((r) => r.key === 'b1')?.zh).toBe('改过')
  })
})
