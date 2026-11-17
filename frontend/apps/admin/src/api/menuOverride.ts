// 菜单定制接口。菜单本身在 layouts/menu.ts 里由代码声明，这里只读写客户改过的部分。
import type { components } from './schema'
import { download, request } from './http'

type Schemas = components['schemas']
/** 生成的类型把可以为空的字段写成了必有的，这里改正 */
export type MenuOverride = Omit<Schemas['MenuOverrideView'], 'sortOrder' | 'parentKey'> & {
  sortOrder: number | null
  parentKey: string | null
}
export interface MenuOverrideRow {
  menuKey: string
  titles: Record<string, string>
  hidden: boolean
  sortOrder: number | null
  parentKey: string | null
  /** 之前没改过的菜单为 null */
  version: number | null
}

const BASE = '/api/platform/menu-overrides'

export const menuOverrideApi = {
  list: () => request<MenuOverride[]>('GET', BASE),
  save: (rows: MenuOverrideRow[]) => request<MenuOverride[]>('PUT', BASE, { body: { rows } }),
  reset: (keys: string[]) => request<MenuOverride[]>('POST', `${BASE}/reset`, { body: { keys } }),
  exportFile: () => download(`${BASE}/export`),
  importFile: (file: unknown) => request<MenuOverride[]>('POST', `${BASE}/import`, { body: file }),
}
