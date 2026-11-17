// 字典的显示名称：登录后（以及切换语言后）读一次当前语言的全部字典名称，合并进界面的翻译里。
// 页面用 t(dictKey('masterdata.materialType', 'RAW')) 显示，客户在"字典配置"里改了名称，所有页面都跟着变。
import { defineStore } from 'pinia'
import { ref } from 'vue'
import { dictApi } from '@/api/dict'
import { i18n } from '@/locales'

/** 字典值的翻译键，例如 dict.masterdata.materialType.RAW */
export const dictKey = (dictCode: string, value: string) => `dict.${dictCode}.${value}`

export const useDictStore = defineStore('dict', () => {
  const loadedLocale = ref('')

  /** 读取失败时页面显示编码本身，不影响使用 */
  async function load(force = false) {
    const locale = i18n.global.locale.value
    if (loadedLocale.value === locale && !force) return
    const labels = await dictApi.labels().catch(() => ({}) as Record<string, Record<string, string>>)
    // 字典编码里的点表示层级：masterdata.materialType → { masterdata: { materialType: {...} } }
    const nested: Record<string, unknown> = {}
    for (const [code, values] of Object.entries(labels)) {
      let node = nested
      for (const part of code.split('.')) node = (node[part] ??= {}) as Record<string, unknown>
      Object.assign(node, values)
    }
    i18n.global.mergeLocaleMessage(locale, { dict: nested })
    loadedLocale.value = locale
  }

  return { load }
})
