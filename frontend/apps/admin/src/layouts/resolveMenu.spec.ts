import { describe, expect, it } from 'vitest'
import type { MenuOverride } from '@/api/menuOverride'
import { walkMenu, type MenuGroup } from './menu'
import { canMoveTo, groupKeys, isHidden, resolveMenu, type ResolvedGroup } from './resolveMenu'

// 生产（一级）下面有二级模块"计划"和直接挂的页面"报工"；质量（一级）只有页面
const MENU: MenuGroup[] = [
  {
    kind: 'group',
    key: 'pp',
    title: 'nav.pp',
    children: [
      {
        kind: 'group',
        key: 'pp.planning',
        title: 'nav.planning',
        children: [
          { kind: 'item', key: 'pp.order', title: 'nav.order', path: '/order' },
          { kind: 'item', key: 'pp.plan', title: 'nav.plan', path: '/plan', permission: 'pp.plan.read' },
        ],
      },
      { kind: 'item', key: 'pp.report', title: 'nav.report', path: '/report' },
    ],
  },
  { kind: 'group', key: 'qm', title: 'nav.qm', children: [{ kind: 'item', key: 'qm.check', title: 'nav.check', path: '/check' }] },
]

function override(key: string, o: Partial<MenuOverride>): [string, MenuOverride] {
  return [key, { menuKey: key, titles: {}, hidden: false, sortOrder: null, parentKey: null, version: 0, updatedBy: '', updatedAt: '', ...o }]
}

const resolve = (overrides: [string, MenuOverride][], locale = 'zh-CN', can = () => true) =>
  resolveMenu(MENU, new Map(overrides), locale, (k) => `T(${k})`, can)

/** 把结果画成简单的字符串，方便比较：模块 [ 子项 ] */
const shape = (nodes: { kind: string; key: string; children?: unknown[] }[]): string =>
  nodes.map((n) => (n.kind === 'group' ? `${n.key}[${shape(n.children as never)}]` : n.key)).join(',')

describe('resolveMenu', () => {
  it('三级结构：一级模块下可以有二级模块，也可以直接放页面；没有权限的页面不显示', () => {
    expect(shape(resolve([], 'zh-CN', () => false))).toBe('pp[pp.planning[pp.order],pp.report],qm[qm.check]')
  })

  it('A 客户叫订单管理，B 客户改成工单管理：按当前语言替换名称，没改的语言用默认', () => {
    const overrides = [override('pp.order', { titles: { 'zh-CN': '工单管理' } })]
    const planning = (menu: ResolvedGroup[]) => menu[0]!.children[0] as ResolvedGroup
    expect(planning(resolve(overrides)).children[0]?.title).toBe('工单管理')
    expect(planning(resolve(overrides, 'en-US')).children[0]?.title).toBe('T(nav.order)')
  })

  it('隐藏、排序、换模块；模块空了就不显示（二级模块空了，一级模块也跟着消失）', () => {
    const menu = resolve([
      override('pp.plan', { hidden: true }),
      override('pp.report', { hidden: true }),
      override('pp.order', { parentKey: 'qm', sortOrder: 99 }),
      override('qm', { sortOrder: 1 }),
    ])
    expect(shape(menu)).toBe('qm[qm.check,pp.order]')
  })

  it('二级模块可以整体移到别的一级模块下，并和页面一起排序', () => {
    const menu = resolve([override('pp.planning', { parentKey: 'qm', sortOrder: 1 })])
    expect(shape(menu)).toBe('pp[pp.report],qm[pp.planning[pp.order,pp.plan],qm.check]')
  })

  it('不能超过三级：二级模块不能移到二级模块下，一级模块不能移动；不合法的定制按默认显示', () => {
    const entries = new Map(walkMenu(MENU).map((e) => [e.node.key, e]))
    const e = (k: string) => entries.get(k)!
    expect(canMoveTo(e('pp.order'), e('qm'))).toBe(true)
    expect(canMoveTo(e('pp.order'), e('pp.planning'))).toBe(true)
    expect(canMoveTo(e('pp.planning'), e('qm'))).toBe(true)
    expect(canMoveTo(e('qm'), e('pp'))).toBe(false)
    expect(canMoveTo(e('pp.order'), e('pp.report'))).toBe(false)
    expect(shape(resolve([override('qm', { parentKey: 'pp.planning' })]))).toBe(
      'pp[pp.planning[pp.order,pp.plan],pp.report],qm[qm.check]',
    )
  })

  it('隐藏任何一级上级模块，下面的页面都算隐藏，直接打开也不行', () => {
    const overrides = new Map([override('pp', { hidden: true })])
    expect(isHidden(MENU, overrides, 'pp.order')).toBe(true)
    expect(isHidden(MENU, overrides, 'qm.check')).toBe(false)
    // 页面移到别的模块后，按新的上级判断
    overrides.set(...override('pp.order', { parentKey: 'qm' }))
    expect(isHidden(MENU, overrides, 'pp.order')).toBe(false)
  })

  it('左侧菜单默认展开全部模块（包括二级模块）', () => {
    expect(groupKeys(resolve([]))).toEqual(['pp', 'pp.planning', 'qm'])
  })
})
