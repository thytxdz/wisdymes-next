import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { orderApi } from '@/api/planning'
import { useSessionStore } from '@/stores/session'
import OrderListView from './OrderListView.vue'

vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))

// 用户在"设置"里把状态的初始值设成了"已下达"，并隐藏了"已分批"列
vi.mock('@/api/viewSetting', () => ({
  viewSettingApi: {
    get: vi.fn().mockResolvedValue({
      search: { defaults: { statuses: 'RELEASED' } },
      columns: [{ key: 'batchQuantity', visible: false }],
    }),
  },
}))

vi.mock('@/api/planning', async (original) => ({
  ...(await original<typeof import('@/api/planning')>()),
  orderApi: {
    search: vi.fn().mockResolvedValue({
      items: [
        {
          id: '1',
          code: 'PO2611240001',
          planId: null,
          planCode: null,
          product: { id: '9', code: '2101700XCV13A', name: 'CV13 电芯', spec: null, unit: 'pcs' },
          quantity: 100000,
          planStart: null,
          planEnd: null,
          source: 'MES',
          batchMode: 'MANUAL',
          status: 'RELEASED',
          workOrderCount: 4,
          batchCount: 2,
          batchQuantity: 60000,
          completedQuantity: 0,
          shortReason: null,
          releasedBy: 'planner',
          releasedAt: '2026-11-24T08:00:00Z',
          completedBy: null,
          completedAt: null,
          remark: null,
          createdAt: '2026-11-24T07:00:00Z',
          version: 1,
        },
      ],
      total: 1,
      page: 1,
      size: 20,
    }),
  },
}))

function mountAs(permissions: string[]) {
  const pinia = createPinia()
  setActivePinia(pinia)
  useSessionStore().me = {
    username: 'u',
    displayName: 'U',
    locale: 'zh-CN',
    mustChangePassword: false,
    permissions,
    passwordNotice: null,
    passwordExpiresInDays: null,
  }
  return mount(OrderListView, { global: { plugins: [pinia, i18n, ElementPlus] } })
}

describe('OrderListView', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'zh-CN'
    vi.mocked(orderApi.search).mockClear()
  })

  it('显示订单、产品、分批方式和状态', async () => {
    const wrapper = mountAs(['planning.order.read'])
    await flushPromises()
    expect(wrapper.text()).toContain('PO2611240001')
    expect(wrapper.text()).toContain('CV13 电芯')
    expect(wrapper.text()).toContain('手动分批')
    expect(wrapper.text()).toContain('已下达')
  })

  it('按用户的设置带上状态初始值，隐藏的列不显示', async () => {
    const wrapper = mountAs(['planning.order.read'])
    await flushPromises()
    expect(vi.mocked(orderApi.search).mock.calls[0]?.[0]).toMatchObject({ statuses: ['RELEASED'] })
    expect(wrapper.text()).not.toContain('已分批')
  })

  it('没有新增权限不显示新建，已下达的订单不显示删除', async () => {
    const viewer = mountAs(['planning.order.read'])
    await flushPromises()
    expect(viewer.find('[data-test="create"]').exists()).toBe(false)
    const planner = mountAs(['planning.order.read', 'planning.order.create', 'planning.order.delete'])
    await flushPromises()
    expect(planner.find('[data-test="create"]').exists()).toBe(true)
    expect(planner.find('[data-test="delete"]').exists()).toBe(false)
  })
})
