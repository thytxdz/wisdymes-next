// 列表页的个人设置：读取、合并、保存。设置只对当前用户生效，换电脑登录也还在。
import { computed, ref } from 'vue'
import { viewSettingApi } from '@/api/viewSetting'
import { showError } from '@/utils/feedback'
import { resolveColumns, resolveDefaults, resolveFields, toSettings } from './resolve'
import type { ListColumn, ResolvedColumn, ResolvedField, SearchField, ViewSettings } from './types'

/**
 * @param viewKey 页面标识，格式为 模块.对象.页面，例如 masterdata.material.list
 */
export function useViewSettings(viewKey: string, fields: SearchField[], columns: ListColumn[]) {
  const settings = ref<ViewSettings>({})

  const searchFields = computed(() => resolveFields(fields, settings.value))
  const tableColumns = computed(() => resolveColumns(columns, settings.value))
  const defaults = computed(() => resolveDefaults(searchFields.value, settings.value))

  /** 读取设置失败时用页面默认样子，不影响使用。 */
  async function load() {
    try {
      settings.value = await viewSettingApi.get(viewKey)
    } catch {
      settings.value = {}
    }
  }

  async function save(nextFields: ResolvedField[], nextDefaults: Record<string, unknown>, nextColumns: ResolvedColumn[]) {
    const next = toSettings(nextFields, nextDefaults, nextColumns)
    await viewSettingApi.save(viewKey, next)
    settings.value = next
  }

  async function reset() {
    await viewSettingApi.reset(viewKey)
    settings.value = {}
  }

  /** 用户在表格上拖动列宽后自动保存（停止拖动半秒后保存一次）。 */
  let widthTimer: ReturnType<typeof setTimeout> | undefined
  function changeColumnWidth(key: string, width: number) {
    const nextColumns = tableColumns.value.map((c) => (c.key === key ? { ...c, width: Math.round(width) } : c))
    settings.value = toSettings(searchFields.value, settings.value.search?.defaults ?? {}, nextColumns)
    clearTimeout(widthTimer)
    widthTimer = setTimeout(() => viewSettingApi.save(viewKey, settings.value).catch(showError), 500)
  }

  return { searchFields, tableColumns, defaults, load, save, reset, changeColumnWidth }
}
