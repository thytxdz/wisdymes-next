// 把"页面代码里声明的条件和列"与"用户保存的设置"合并成实际生效的样子。
// 规则：按用户保存的顺序排；代码里新加的条件或列排在最后，按代码里的默认决定是否显示；
// 代码里已经删掉的条件或列，即使用户设置里还有，也忽略。
import type { ListColumn, ResolvedColumn, ResolvedField, SearchField, ViewSettings } from './types'

function merge<T extends { key: string; visible?: boolean }>(
  declared: T[],
  saved: { key: string; visible: boolean; width?: number }[] | undefined,
): (T & { visible: boolean; width?: number })[] {
  const byKey = new Map(declared.map((item) => [item.key, item]))
  const result: (T & { visible: boolean; width?: number })[] = []
  for (const s of saved ?? []) {
    const item = byKey.get(s.key)
    if (!item) continue
    byKey.delete(s.key)
    const width = s.width ?? (item as { width?: number }).width
    result.push({ ...item, visible: s.visible, ...(width !== undefined ? { width } : {}) })
  }
  for (const item of byKey.values()) result.push({ ...item, visible: item.visible ?? true })
  return result
}

export function resolveFields(declared: SearchField[], settings: ViewSettings): ResolvedField[] {
  return merge(declared, settings.search?.fields)
}

export function resolveColumns(declared: ListColumn[], settings: ViewSettings): ResolvedColumn[] {
  return merge(declared, settings.columns)
}

/** 查询条件的初始值：只取页面里还存在、而且是显示状态的条件。 */
export function resolveDefaults(fields: ResolvedField[], settings: ViewSettings): Record<string, unknown> {
  const saved = settings.search?.defaults ?? {}
  return Object.fromEntries(
    fields.filter((f) => f.visible && saved[f.key] !== undefined && saved[f.key] !== '').map((f) => [f.key, saved[f.key]]),
  )
}

/** 把用户在弹窗里调好的样子转换成要保存的设置。 */
export function toSettings(
  fields: ResolvedField[],
  defaults: Record<string, unknown>,
  columns: ResolvedColumn[],
): ViewSettings {
  return {
    search: {
      fields: fields.map((f) => ({ key: f.key, visible: f.visible })),
      defaults: Object.fromEntries(
        Object.entries(defaults).filter(([, v]) => v !== undefined && v !== null && v !== ''),
      ),
    },
    columns: columns.map((c) => ({ key: c.key, visible: c.visible, ...(c.width ? { width: c.width } : {}) })),
  }
}
