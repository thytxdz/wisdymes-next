// 当前登录用户和权限（2026-11-26）。第一版用和管理端一样的登录会话（cookie），本地不存密码。
// 以后打成 Android 壳（Capacitor）时改成刷工牌登录 + 令牌（待更新列表）。
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { authApi, type Me } from '@/api/auth'
import { deviceLocale, setLocale, type AppLocale } from '@/locales'

export const useSessionStore = defineStore('session', () => {
  const me = ref<Me | null>(null)
  const loaded = ref(false)
  const permissions = computed(() => new Set(me.value?.permissions ?? []))

  function apply(user: Me | null) {
    me.value = user
    loaded.value = true
    // 这台设备选过语言就用设备的（PDA 可以按设备设置），否则用用户自己的
    const locale = deviceLocale() ?? (user?.locale as AppLocale | undefined)
    if (locale) setLocale(locale)
  }

  async function load() {
    if (loaded.value) return
    try {
      apply(await authApi.me())
    } catch {
      apply(null)
    }
  }

  async function login(username: string, password: string) {
    apply(await authApi.login(username, password))
  }

  async function logout() {
    await authApi.logout().catch(() => undefined)
    me.value = null
  }

  function can(permission: string) {
    return permissions.value.has(permission)
  }

  return { me, loaded, load, login, logout, can }
})
