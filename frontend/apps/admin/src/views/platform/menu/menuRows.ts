// 菜单定制页面的行：每个模块一行、每个页面一行，按代码里的层级挂成树（最多三级）。
// 行内编辑的样板：页面保存每一行打开时的样子，改过的行（dirty）才提交；保存时逐行带版本号。
import type { MenuOverride, MenuOverrideRow } from '@/api/menuOverride'
import { defaultOrder } from '@/layouts/resolveMenu'
import type { MenuGroup, MenuNode } from '@/layouts/menu'

export interface EditableMenuRow {
  key: string
  kind: 'group' | 'item'
  /** 代码里的名称（翻译键） */
  defaultTitle: string
  /** 代码里的上级模块（一级模块为 null） */
  defaultGroup: string | null
  /** 第几级：一级模块是 1 */
  depth: number
  defaultOrder: number
  zh: string
  en: string
  hidden: boolean
  sortOrder: number | null
  parentKey: string | null
  version: number | null
  children?: EditableMenuRow[]
  /** 按查询条件筛选后显示的下级（表格按它显示树）；没有查询条件时就是 children */
  shown?: EditableMenuRow[]
}

export function buildRows(menu: MenuGroup[], overrides: Map<string, MenuOverride>): EditableMenuRow[] {
  const row = (node: MenuNode, parent: string | null, depth: number, index: number): EditableMenuRow => {
    const o = overrides.get(node.key)
    return {
      key: node.key,
      kind: node.kind,
      defaultTitle: node.title,
      defaultGroup: parent,
      depth,
      defaultOrder: defaultOrder(index),
      zh: o?.titles['zh-CN'] ?? '',
      en: o?.titles['en-US'] ?? '',
      hidden: o?.hidden ?? false,
      sortOrder: o?.sortOrder ?? null,
      parentKey: o?.parentKey ?? null,
      version: o?.version ?? null,
      children:
        node.kind === 'group' ? node.children.map((child, i) => row(child, node.key, depth + 1, i)) : undefined,
    }
  }
  return menu.map((g, i) => row(g, null, 1, i))
}

export function flatten(rows: EditableMenuRow[]): EditableMenuRow[] {
  return rows.flatMap((r) => [r, ...flatten(r.children ?? [])])
}

/** 提交给后端的一行（不含树结构） */
export function toPayload(row: EditableMenuRow): MenuOverrideRow {
  const titles: Record<string, string> = {}
  if (row.zh.trim()) titles['zh-CN'] = row.zh.trim()
  if (row.en.trim()) titles['en-US'] = row.en.trim()
  return {
    menuKey: row.key,
    titles,
    hidden: row.hidden,
    sortOrder: row.sortOrder,
    parentKey: row.parentKey && row.parentKey !== row.defaultGroup ? row.parentKey : null,
    version: row.version,
  }
}

/** 和打开页面时相比改过了吗 */
export function isDirty(row: EditableMenuRow, original: EditableMenuRow | undefined): boolean {
  if (!original) return true
  return JSON.stringify(toPayload(row)) !== JSON.stringify(toPayload(original))
}

/** 这一行有定制（和代码里的默认不一样） */
export function isCustomized(row: EditableMenuRow): boolean {
  const p = toPayload(row)
  return Object.keys(p.titles).length > 0 || p.hidden || p.sortOrder !== null || p.parentKey !== null
}

/**
 * 按条件筛选树：符合条件的行显示出来，它的上级模块也显示（并展开），方便看到它在哪里；
 * 模块本身符合条件时，下面的内容全部显示。结果写在每行的 shown 上（行对象不复制，编辑照常生效）。
 * 返回要显示的一级模块和要展开的模块。没有条件（match 为 null）时全部显示、不展开。
 */
export function filterRows(
  rows: EditableMenuRow[],
  match: ((row: EditableMenuRow) => boolean) | null,
): { roots: EditableMenuRow[]; expand: Set<string> } {
  const expand = new Set<string>()
  const showAll = (row: EditableMenuRow) => {
    row.shown = row.children
    row.children?.forEach(showAll)
  }
  const visit = (row: EditableMenuRow): boolean => {
    if (!match || match(row)) {
      showAll(row)
      return true
    }
    const visible = (row.children ?? []).filter(visit)
    row.shown = row.children ? visible : undefined
    if (visible.length > 0) expand.add(row.key)
    return visible.length > 0
  }
  return { roots: rows.filter(visit), expand }
}
