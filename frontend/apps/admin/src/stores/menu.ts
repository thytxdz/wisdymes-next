// 菜单定制：登录后读一次客户改过的菜单（名称、隐藏、顺序、分组），左侧菜单、页面标题和路由都按它来。
import { defineStore } from 'pinia'
import { ref } from 'vue'
import { menuOverrideApi, type MenuOverride } from '@/api/menuOverride'
import { MENU } from '@/layouts/menu'
import { isHidden } from '@/layouts/resolveMenu'
import { i18n } from '@/locales'

export const useMenuStore = defineStore('menu', () => {
  const overrides = ref(new Map<string, MenuOverride>())
  const loaded = ref(false)

  function apply(list: MenuOverride[]) {
    overrides.value = new Map(list.map((o) => [o.menuKey, o]))
    loaded.value = true
  }

  /** 读取失败时按代码里的默认菜单显示，不影响使用 */
  async function load(force = false) {
    if (loaded.value && !force) return
    apply(await menuOverrideApi.list().catch(() => []))
  }

  /** 菜单（或页面标题）的名称：客户改过就用改过的，否则用代码里的翻译 */
  function titleOf(key: string | undefined, defaultTitleKey: string) {
    const custom = key ? overrides.value.get(key)?.titles[i18n.global.locale.value] : undefined
    return custom || i18n.global.t(defaultTitleKey)
  }

  function hidden(key: string) {
    return isHidden(MENU, overrides.value, key)
  }

  return { overrides, loaded, load, apply, titleOf, hidden }
})
