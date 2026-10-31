// 当前登录用户和权限。页面判断按钮是否显示用 session.can('权限编码')。
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { authApi, type Me } from '@/api/auth'
import { setLocale, type AppLocale } from '@/locales'

export const useSessionStore = defineStore('session', () => {
  const me = ref<Me | null>(null)
  const loaded = ref(false)
  const permissions = computed(() => new Set(me.value?.permissions ?? []))

  function apply(user: Me | null) {
    me.value = user
    loaded.value = true
    if (user) setLocale(user.locale as AppLocale)
  }

  /** 打开页面时调用一次：已登录就取回用户信息，未登录则保持空。 */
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

  async function changeLocale(locale: AppLocale) {
    setLocale(locale)
    if (me.value) {
      await authApi.changeLocale(locale)
      me.value = { ...me.value, locale }
    }
  }

  async function changePassword(currentPassword: string, newPassword: string) {
    await authApi.changePassword(currentPassword, newPassword)
    if (me.value) me.value = { ...me.value, mustChangePassword: false }
  }

  /** 是否拥有某个权限，例如 can('masterdata.material.write') */
  function can(permission: string) {
    return permissions.value.has(permission)
  }

  return { me, loaded, load, login, logout, changeLocale, changePassword, can, apply }
})
