import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { useSessionStore } from '@/stores/session'
import PartnerListView from './PartnerListView.vue'

vi.mock('@/api/viewSetting', () => ({ viewSettingApi: { get: vi.fn().mockResolvedValue({}) } }))

const search = vi.fn().mockResolvedValue({
  items: [
    {
      id: '1', code: 'S001', name: '德国设备商', shortName: 'DE-EQ', supplierTypes: ['EQUIPMENT', 'TOOLING_SPARE'], country: 'DE',
      address: null, contactName: 'Hans', contactPhone: null, contactEmail: null, status: 'ACTIVE', missing: [],
      remark: null, ext: {}, version: 0, updatedBy: 'admin', updatedAt: '2026-11-17T00:00:00Z',
    },
  ],
  total: 1,
})
vi.mock('@/api/partner', () => ({
  partnerApi: () => ({ search }),
  SUPPLIER_TYPES: ['MATERIAL', 'EQUIPMENT', 'TOOLING_SPARE'],
  supplierApi: { types: vi.fn().mockResolvedValue([{ value: 'EQUIPMENT', label: '设备' }]) },
}))

function mountAs(kind: 'customer' | 'supplier', permissions: string[]) {
  const pinia = createPinia()
  setActivePinia(pinia)
  useSessionStore().me = {
    username: 'u', displayName: 'U', locale: 'zh-CN', mustChangePassword: false, permissions,
    passwordNotice: null, passwordExpiresInDays: null,
  }
  return mount(PartnerListView, { props: { kind }, global: { plugins: [pinia, i18n, ElementPlus] } })
}

describe('PartnerListView', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'zh-CN'
    i18n.global.mergeLocaleMessage('zh-CN', { dict: { masterdata: { supplierType: { EQUIPMENT: '设备', TOOLING_SPARE: '工装备件' } } } })
  })

  it('供应商页面显示供应商类型（多个）和国家名称（按当前语言）', async () => {
    const wrapper = mountAs('supplier', ['masterdata.supplier.read'])
    await flushPromises()
    expect(wrapper.text()).toContain('供应商编码')
    expect(wrapper.text()).toContain('设备 / 工装备件')
    expect(wrapper.text()).toContain('德国')
    expect(wrapper.find('[data-test=create]').exists()).toBe(false)
  })

  it('客户页面没有供应商类型列；有新增权限时显示新建', async () => {
    const wrapper = mountAs('customer', ['masterdata.customer.read', 'masterdata.customer.create'])
    await flushPromises()
    expect(wrapper.text()).toContain('客户编码')
    expect(wrapper.text()).not.toContain('供应商类型')
    expect(wrapper.find('[data-test=create]').exists()).toBe(true)
  })
})
