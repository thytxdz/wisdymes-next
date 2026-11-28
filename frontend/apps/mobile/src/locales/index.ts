import { Locale } from 'vant'
import vantEnUS from 'vant/es/locale/lang/en-US'
import vantZhCN from 'vant/es/locale/lang/zh-CN'
import { createI18n } from 'vue-i18n'
import enUS from './en-US'
import zhCN from './zh-CN'

export type AppLocale = 'zh-CN' | 'en-US'

export const LOCALES: { value: AppLocale; label: string }[] = [
  { value: 'zh-CN', label: '简体中文' },
  { value: 'en-US', label: 'English' },
]

const DEVICE_LOCALE_KEY = 'wisdymes.mobile.locale'

export const i18n = createI18n({
  legacy: false,
  locale: 'zh-CN' as AppLocale,
  fallbackLocale: 'zh-CN',
  messages: { 'zh-CN': zhCN, 'en-US': enUS },
})

/** 切换语言：界面文字和 Vant 组件自带文字一起切 */
export function setLocale(locale: AppLocale) {
  if (!LOCALES.some((l) => l.value === locale)) return
  i18n.global.locale.value = locale
  document.documentElement.lang = locale
  Locale.use(locale, locale === 'en-US' ? vantEnUS : vantZhCN)
}

/** 这台设备选的语言（PDA 可以按设备设置，记在浏览器里）；没选过返回 null */
export function deviceLocale(): AppLocale | null {
  try {
    const v = localStorage.getItem(DEVICE_LOCALE_KEY)
    return LOCALES.some((l) => l.value === v) ? (v as AppLocale) : null
  } catch {
    return null
  }
}

export function saveDeviceLocale(locale: AppLocale) {
  try {
    localStorage.setItem(DEVICE_LOCALE_KEY, locale)
  } catch {
    // 浏览器不让存就算了
  }
}
