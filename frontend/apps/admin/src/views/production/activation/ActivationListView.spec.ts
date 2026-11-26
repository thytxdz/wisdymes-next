import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { activationApi } from '@/api/production'
import { useSessionStore } from '@/stores/session'
import ActivationListView from './ActivationListView.vue'

// 用户在"设置"里把激活状态的初始值设成了"已激活"
vi.mock('@/api/viewSetting', () => ({
  viewSettingApi: {
    get: vi.fn().mockResolvedValue({ search: { defaults: { activated: true } } }),
  },
}))

vi.mock('@/api/production', async (original) => ({
  ...(await original<typeof import('@/api/production')>()),
  activationApi: {
    options: vi.fn().mockResolvedValue({
      lines: [{ id: '5', code: 'L01', name: 'A 线' }],
      operations: [{ id: '7', code: 'OP-W', names: { 'zh-CN': '卷绕' } }],
    }),
    search: vi.fn().mockResolvedValue({
      items: [
        {
          equipmentId: '1',
          code: 'WIND-01',
          name: '1 号卷绕机',
          lines: [{ id: '5', code: 'L01', name: 'A 线' }],
          operations: [{ id: '7', code: 'OP-W', names: { 'zh-CN': '卷绕' } }],
          activation: {
            id: '100',
            batchId: '30',
            batchCode: 'B261125001',
            batchStatus: 'PAUSED',
            orderCode: 'PO2611250001',
            productCode: '2101700XCV13A',
            productName: 'CV13 电芯',
            workOrderCode: 'PO2611250001-2',
            operation: { id: '7', code: 'OP-W', names: { 'zh-CN': '卷绕' } },
            line: { id: '5', code: 'L01', name: 'A 线' },
            remark: null,
            startedBy: 'leader',
            startedAt: '2026-11-25T08:00:00Z',
          },
        },
        {
          equipmentId: '2',
          code: 'WIND-02',
          name: null,
          lines: [{ id: '5', code: 'L01', name: 'A 线' }],
          operations: [{ id: '7', code: 'OP-W', names: { 'zh-CN': '卷绕' } }],
          activation: null,
        },
      ],
      total: 2,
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
  return mount(ActivationListView, { global: { plugins: [pinia, i18n, ElementPlus] } })
}

describe('ActivationListView', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'zh-CN'
    vi.mocked(activationApi.search).mockClear()
  })

  it('显示设备、产线、工序、当前批次和暂停标记，没激活的显示未激活', async () => {
    const wrapper = mountAs(['production.activation.read'])
    await flushPromises()
    expect(wrapper.text()).toContain('WIND-01')
    expect(wrapper.text()).toContain('A 线')
    expect(wrapper.text()).toContain('卷绕')
    expect(wrapper.text()).toContain('B261125001')
    expect(wrapper.text()).toContain('CV13 电芯')
    expect(wrapper.text()).toContain('暂停')
    expect(wrapper.text()).toContain('未激活')
  })

  it('按用户的设置带上激活状态初始值', async () => {
    mountAs(['production.activation.read'])
    await flushPromises()
    expect(vi.mocked(activationApi.search).mock.calls[0]?.[0]).toMatchObject({ activated: true })
  })

  it('只有查看权限时不显示激活、取消，但能看历史', async () => {
    const viewer = mountAs(['production.activation.read'])
    await flushPromises()
    expect(viewer.find('[data-test="activate"]').exists()).toBe(false)
    expect(viewer.find('[data-test="cancel"]').exists()).toBe(false)
    expect(viewer.find('[data-test="batch-activate"]').exists()).toBe(false)
    expect(viewer.find('[data-test="history"]').exists()).toBe(true)
    const leader = mountAs(['production.activation.read', 'production.activation.activate'])
    await flushPromises()
    expect(leader.find('[data-test="activate"]').exists()).toBe(true)
    expect(leader.findAll('[data-test="cancel"]').length).toBe(1)
  })
})
