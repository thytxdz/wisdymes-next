import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it } from 'vitest'
import { i18n } from '@/locales'
import { useSessionStore } from '@/stores/session'
import HomeView from './HomeView.vue'

describe('HomeView', () => {
  let pinia: ReturnType<typeof createPinia>
  beforeEach(() => {
    pinia = createPinia()
    setActivePinia(pinia)
    i18n.global.locale.value = 'zh-CN'
  })

  it('按当前语言显示欢迎语', async () => {
    const wrapper = mount(HomeView, { global: { plugins: [i18n, ElementPlus, pinia] } })
    expect(wrapper.text()).toContain('欢迎使用 WisdyMES')

    i18n.global.locale.value = 'en-US'
    await wrapper.vm.$nextTick()
    expect(wrapper.text()).toContain('Welcome to WisdyMES')
  })

  it('问候语带上当前用户的显示名', async () => {
    const wrapper = mount(HomeView, { global: { plugins: [i18n, ElementPlus, pinia] } })
    expect(wrapper.find('.greeting').text()).toMatch(/^(早上好|下午好|晚上好)$/)

    useSessionStore().me = { displayName: '张三' } as never
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.greeting').text()).toMatch(/^(早上好|下午好|晚上好)，张三$/)
  })
})
