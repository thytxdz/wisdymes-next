import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it } from 'vitest'
import { i18n } from '@/locales'
import HomeView from './HomeView.vue'

describe('HomeView', () => {
  it('按当前语言显示欢迎语', async () => {
    const wrapper = mount(HomeView, { global: { plugins: [i18n, ElementPlus] } })
    expect(wrapper.text()).toContain('欢迎使用 WisdyMES')

    i18n.global.locale.value = 'en-US'
    await wrapper.vm.$nextTick()
    expect(wrapper.text()).toContain('Welcome to WisdyMES')
  })
})
