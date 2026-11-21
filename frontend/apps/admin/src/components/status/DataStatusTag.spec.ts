import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it } from 'vitest'
import { i18n } from '@/locales'
import DataStatusTag from './DataStatusTag.vue'

describe('DataStatusTag', () => {
  const render = (missing?: string[]) =>
    mount(DataStatusTag, { props: { status: 'DRAFT', missing }, global: { plugins: [i18n, ElementPlus] } })

  it('草稿还有启用前必填的字段没填时，显示"待补充"', () => {
    i18n.global.locale.value = 'zh-CN'
    expect(render(['name']).find('[data-test=incomplete]').text()).toBe('待补充')
  })

  it('填全了就不显示', () => {
    expect(render([]).find('[data-test=incomplete]').exists()).toBe(false)
    expect(render().find('[data-test=incomplete]').exists()).toBe(false)
  })
})
