import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { useSessionStore } from '@/stores/session'
import UomListView from './UomListView.vue'

vi.mock('@/api/viewSetting', () => ({ viewSettingApi: { get: vi.fn().mockResolvedValue({}) } }))

function uom(id: string, code: string, zh: string, category: string | null, factor: number | null) {
  return {
    id, code, names: { 'zh-CN': zh }, category, factor, decimals: 3, standardCode: null, status: 'ACTIVE',
    missing: [], remark: '', ext: {}, version: 0, updatedBy: 'admin', updatedAt: '2026-11-17T00:00:00Z',
  }
}

vi.mock('@/api/uom', async (original) => ({
  ...(await original<typeof import('@/api/uom')>()),
  uomApi: {
    list: vi.fn().mockResolvedValue([
      uom('1', 'kg', '千克', 'MASS', 1),
      uom('2', 't', '吨', 'MASS', 1000),
      uom('3', 'roll', '卷', 'PACKAGE', null),
    ]),
  },
}))

describe('UomListView', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'zh-CN'
  })

  it('换算关系写成一句话；包装类提示在物料上维护', async () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    useSessionStore().me = {
      username: 'u', displayName: 'U', locale: 'zh-CN', mustChangePassword: false,
      permissions: ['masterdata.uom.read'], passwordNotice: null, passwordExpiresInDays: null,
    }
    const wrapper = mount(UomListView, { global: { plugins: [pinia, i18n, ElementPlus] } })
    await flushPromises()
    expect(wrapper.text()).toContain('1 t = 1000 kg')
    expect(wrapper.text()).toContain('基准单位')
    expect(wrapper.text()).toContain('在物料上维护')
    expect(wrapper.text()).toContain('千克')
    expect(wrapper.find('[data-test=create]').exists()).toBe(false)
  })
})
