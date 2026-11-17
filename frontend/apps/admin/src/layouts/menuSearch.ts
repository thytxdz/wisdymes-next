// 侧栏的页面搜索：把实际显示的菜单（已按语言、定制和权限处理过）摊平成页面列表，按名称或所属模块查找。
import type { ResolvedGroup, ResolvedNode } from './resolveMenu'

export interface PageEntry {
  /** 页面名称 */
  title: string
  /** 所属模块，例如“基础数据 / 工厂模型” */
  trail: string
  path: string
}

export function flattenPages(menu: ResolvedGroup[]): PageEntry[] {
  const pages: PageEntry[] = []
  const walk = (nodes: ResolvedNode[], trail: string[]) => {
    for (const node of nodes) {
      if (node.kind === 'item') pages.push({ title: node.title, trail: trail.join(' / '), path: node.path })
      else walk(node.children, [...trail, node.title])
    }
  }
  walk(menu, [])
  return pages
}

/** 不区分大小写，空格分开的每个词都要出现在名称或模块里；名称里能找到的排在前面 */
export function searchPages(pages: PageEntry[], query: string): PageEntry[] {
  const words = query.trim().toLowerCase().split(/\s+/).filter(Boolean)
  if (words.length === 0) return []
  const matched = pages.filter((p) => {
    const text = `${p.title} ${p.trail}`.toLowerCase()
    return words.every((w) => text.includes(w))
  })
  const inTitle = (p: PageEntry) => words.every((w) => p.title.toLowerCase().includes(w))
  return [...matched.filter(inTitle), ...matched.filter((p) => !inTitle(p))]
}

/** 某个页面所在的各级模块编码（从一级到二级），用来只展开当前页面所在的模块；不在菜单里的页面返回空 */
export function ancestorKeys(menu: ResolvedGroup[], path: string): string[] {
  const find = (nodes: ResolvedNode[], trail: string[]): string[] | null => {
    for (const node of nodes) {
      if (node.kind === 'item') {
        if (node.path === path) return trail
      } else {
        const found = find(node.children, [...trail, node.key])
        if (found) return found
      }
    }
    return null
  }
  return find(menu, []) ?? []
}
