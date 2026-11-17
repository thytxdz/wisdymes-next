import elementEn from 'element-plus/es/locale/lang/en'
import elementZhCn from 'element-plus/es/locale/lang/zh-cn'
import { computed } from 'vue'
import { createI18n } from 'vue-i18n'
import enUS from './en-US'
import zhCN from './zh-CN'

export type AppLocale = 'zh-CN' | 'en-US'

/** 系统提供的语言。新增语言：加一个语言包文件，再在这里登记。 */
export const LOCALES: { value: AppLocale; label: string }[] = [
  { value: 'zh-CN', label: '简体中文' },
  { value: 'en-US', label: 'English' },
]

export const i18n = createI18n({
  legacy: false,
  locale: 'zh-CN' as AppLocale,
  fallbackLocale: 'zh-CN',
  messages: { 'zh-CN': zhCN, 'en-US': enUS },
  // 日期时间的显示格式，页面里用 d(日期, 'long')
  datetimeFormats: {
    'zh-CN': {
      long: { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false },
      short: { year: 'numeric', month: '2-digit', day: '2-digit' },
    },
    'en-US': {
      long: { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false },
      short: { year: 'numeric', month: '2-digit', day: '2-digit' },
    },
  },
})

export function setLocale(locale: AppLocale) {
  if (!LOCALES.some((l) => l.value === locale)) return
  i18n.global.locale.value = locale
  document.documentElement.lang = locale
}

/** Element Plus 组件自带文字（分页、日期选择等）的语言，跟着界面语言走 */
export const elementLocale = computed(() => (i18n.global.locale.value === 'en-US' ? elementEn : elementZhCn))
