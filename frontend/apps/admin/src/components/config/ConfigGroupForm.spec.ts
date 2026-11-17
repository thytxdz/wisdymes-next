import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it, vi } from 'vitest'
import type { ConfigGroupView } from '@/api/config'
import { i18n } from '@/locales'
import ConfigGroupForm from './ConfigGroupForm.vue'

const save = vi.fn().mockImplementation(async (_code: string, _items: unknown) => GROUP(true))
vi.mock('@/api/config', () => ({ configApi: { save: (...args: unknown[]) => save(...args), reset: vi.fn() } }))

function GROUP(canEdit: boolean): ConfigGroupView {
  const item = (key: string, value: number, overridden = false) => ({
    key,
    label: key,
    hint: '',
    type: 'INTEGER' as const,
    value,
    defaultValue: value,
    min: 1,
    max: 100,
    options: [],
    overridden,
    version: overridden ? 3 : undefined,
    updatedBy: '',
    updatedAt: '',
  })
  return {
    code: 'platform.security',
    label: '登录与安全设置',
    standalone: true,
    canEdit,
    sections: [{ code: 'session', label: '会话', items: [item('a', 5), item('b', 30, true)] }],
  } as unknown as ConfigGroupView
}

describe('ConfigGroupForm', () => {
  it('没有修改权限时只读，没有保存按钮', () => {
    const wrapper = mount(ConfigGroupForm, { props: { group: GROUP(false) }, global: { plugins: [i18n, ElementPlus] } })
    expect(wrapper.find('[data-test=save]').exists()).toBe(false)
    expect(wrapper.findAll('input').every((i) => i.attributes('disabled') !== undefined)).toBe(true)
  })

  it('只提交改过的配置项，并带上版本号', async () => {
    const wrapper = mount(ConfigGroupForm, { props: { group: GROUP(true) }, global: { plugins: [i18n, ElementPlus] } })
    const inputs = wrapper.findAll('input')
    await inputs[1]!.setValue('40')
    await inputs[1]!.trigger('change')
    await wrapper.find('[data-test=save]').trigger('click')
    await flushPromises()
    expect(save).toHaveBeenCalledWith('platform.security', [{ key: 'b', value: 40, version: 3 }])
  })

  it('还没保存的修改用橙色标出，并显示修改前的值；取消后恢复', async () => {
    const wrapper = mount(ConfigGroupForm, { props: { group: GROUP(true) }, global: { plugins: [i18n, ElementPlus] } })
    expect(wrapper.findAll('.dirty')).toHaveLength(0)
    const input = wrapper.findAll('input')[0]!
    await input.setValue('7')
    await input.trigger('change')
    expect(wrapper.find('[data-test=a]').classes()).toContain('dirty')
    expect(wrapper.find('[data-test=b]').classes()).not.toContain('dirty')
    expect(wrapper.find('[data-test=was]').text()).toContain('5')
    expect(wrapper.find('[data-test=pending]').exists()).toBe(true)
    await wrapper.findAll('.actions button')[0]!.trigger('click')
    expect(wrapper.findAll('.dirty')).toHaveLength(0)
  })
})
