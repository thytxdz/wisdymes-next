// 把代码里声明的菜单（menu.ts）和客户的菜单定制合并成实际显示的菜单：
// 名称按当前语言替换、隐藏的去掉、按定制的顺序排、移到定制的上级模块；没有权限的菜单项和空模块不显示。
// 菜单最多三级（一级模块 → 二级模块 → 页面），换模块时也不能超过：
// 页面可以移到任何模块下；二级模块只能移到别的一级模块下；一级模块不能移动。
import type { MenuOverride } from '@/api/menuOverride'
import { MENU_CUSTOMIZATION_KEY, walkMenu, type MenuEntry, type MenuGroup } from './menu'

export interface ResolvedItem {
  kind: 'item'
  key: string
  title: string
  path: string
}

export interface ResolvedGroup {
  kind: 'group'
  key: string
  title: string
  children: ResolvedNode[]
}

export type ResolvedNode = ResolvedGroup | ResolvedItem

/** 默认顺序：按代码里的位置，第 1 个是 10、第 2 个是 20……客户填的顺序和它比较 */
export const defaultOrder = (index: number) => (index + 1) * 10

/** 这个菜单（页面或模块）能不能移到 target 模块下 */
export function canMoveTo(entry: MenuEntry, target: MenuEntry): boolean {
  if (target.node.kind !== 'group' || target.node.key === entry.node.key) return false
  if (entry.node.kind === 'item') return true
  // 二级模块只能挂到一级模块下；一级模块不能移动
  return entry.depth === 2 && target.depth === 1
}

/** 实际的上级模块编码：定制里换过且合法就用定制的，否则用代码里的 */
function effectiveParents(menu: MenuGroup[], overrides: Map<string, MenuOverride>) {
  const entries = walkMenu(menu)
  const byKey = new Map(entries.map((e) => [e.node.key, e]))
  const parents = new Map<string, string | null>()
  for (const entry of entries) {
    const moved = overrides.get(entry.node.key)?.parentKey
    const target = moved ? byKey.get(moved) : undefined
    parents.set(entry.node.key, target && canMoveTo(entry, target) ? moved! : (entry.parent?.key ?? null))
  }
  return { entries, parents }
}

export function resolveMenu(
  menu: MenuGroup[],
  overrides: Map<string, MenuOverride>,
  locale: string,
  translate: (key: string) => string,
  can: (permission: string) => boolean,
): ResolvedGroup[] {
  const title = (key: string, defaultKey: string) => overrides.get(key)?.titles[locale] || translate(defaultKey)
  const { entries, parents } = effectiveParents(menu, overrides)

  const children = new Map<string | null, { entry: MenuEntry; order: number }[]>()
  for (const entry of entries) {
    const { node } = entry
    if (overrides.get(node.key)?.hidden) continue
    if (node.kind === 'item' && node.permission && !can(node.permission)) continue
    const parent = parents.get(node.key) ?? null
    const list = children.get(parent) ?? []
    list.push({ entry, order: overrides.get(node.key)?.sortOrder ?? defaultOrder(entry.index) })
    children.set(parent, list)
  }

  const build = (parent: string | null): ResolvedNode[] =>
    (children.get(parent) ?? [])
      .sort((a, b) => a.order - b.order)
      .map(({ entry: { node } }): ResolvedNode | null => {
        if (node.kind === 'item') return { kind: 'item', key: node.key, title: title(node.key, node.title), path: node.path }
        const nested = build(node.key)
        return nested.length ? { kind: 'group', key: node.key, title: title(node.key, node.title), children: nested } : null
      })
      .filter((n): n is ResolvedNode => n !== null)

  // 一级只放模块：页面不会挂到最外层
  return build(null).filter((n): n is ResolvedGroup => n.kind === 'group')
}

/** 全部模块的编码（左侧菜单默认全部展开用） */
export function groupKeys(nodes: ResolvedNode[]): string[] {
  return nodes.flatMap((n) => (n.kind === 'group' ? [n.key, ...groupKeys(n.children)] : []))
}

/** 某个菜单（或它的任何一级上级模块）是否被隐藏。被隐藏的页面也不能直接打开。 */
export function isHidden(menu: MenuGroup[], overrides: Map<string, MenuOverride>, key: string): boolean {
  // 菜单定制页面永远能打开（直接输入网址），否则把它的上级模块隐藏以后就改不回来了
  if (key === MENU_CUSTOMIZATION_KEY) return false
  const { parents } = effectiveParents(menu, overrides)
  for (let current: string | null | undefined = key; current; current = parents.get(current)) {
    if (overrides.get(current)?.hidden) return true
  }
  return false
}
