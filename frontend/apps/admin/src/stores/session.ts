// 当前登录用户和权限。页面判断按钮是否显示用 session.can('权限编码')。
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { authApi, type Me } from '@/api/auth'
import { ElNotification } from 'element-plus'
import { i18n, setLocale, type AppLocale } from '@/locales'
import { useDictStore } from './dict'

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
    const user = await authApi.login(username, password)
    apply(user)
    notifyPassword(user)
  }

  /** 登录后提醒：密码快过期，或者不符合当前规则（设置为"只提醒"时）。必须修改的会被带到修改密码页面，不用提醒 */
  function notifyPassword(user: Me) {
    if (user.mustChangePassword) return
    const t = i18n.global.t
    if (user.passwordNotice === 'WEAK') ElNotification.warning(t('password.weakReminder'))
    else if (user.passwordExpiresInDays != null)
      ElNotification.warning(t('password.expiringReminder', { days: user.passwordExpiresInDays }))
  }

  async function logout() {
    await authApi.logout().catch(() => undefined)
    me.value = null
  }

  async function changeLocale(locale: AppLocale) {
    setLocale(locale)
    // 字典名称按语言读取，切换语言后重新读一次
    await useDictStore().load()
    if (me.value) {
      await authApi.changeLocale(locale)
      me.value = { ...me.value, locale }
    }
  }

  async function changePassword(currentPassword: string, newPassword: string) {
    await authApi.changePassword(currentPassword, newPassword)
    if (me.value) me.value = { ...me.value, mustChangePassword: false }
  }

  /**
   * 是否拥有某个权限，例如 can('masterdata.material.edit')。
   * 以 *. 开头表示"任何模块"，例如 can('*.config.read') 表示有任何一个模块的配置查看权限。
   */
  function can(permission: string) {
    if (permission.startsWith('*.')) {
      const suffix = permission.slice(1)
      return [...permissions.value].some((p) => p.endsWith(suffix))
    }
    return permissions.value.has(permission)
  }

  return { me, loaded, load, login, logout, changeLocale, changePassword, can, apply }
})
