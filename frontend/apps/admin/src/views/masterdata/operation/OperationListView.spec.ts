import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { useSessionStore } from '@/stores/session'
import OperationListView from './OperationListView.vue'

vi.mock('@/api/viewSetting', () => ({ viewSettingApi: { get: vi.fn().mockResolvedValue({}) } }))

function operation(id: string, code: string, zh: string, extra: Record<string, unknown>) {
  return {
    id, code, names: { 'zh-CN': zh }, areaId: null, areaCode: null, areaName: null, polarity: 'NONE',
    reportPoint: false, codingPoint: false, sortOrder: 0, paramCounts: {}, params: [], stations: [],
    status: 'ACTIVE', missing: [], remark: null, ext: {}, version: 0, updatedBy: 'admin',
    updatedAt: '2026-11-19T00:00:00Z', ...extra,
  }
}

vi.mock('@/api/operation', async (original) => ({
  ...(await original<typeof import('@/api/operation')>()),
  operationApi: {
    list: vi.fn().mockResolvedValue([
      operation('1', 'C-COAT', '正极涂布', {
        areaName: '正极', reportPoint: true, paramCounts: { PRODUCT_RESULT: 2, EQUIPMENT_PROCESS: 5 },
      }),
      operation('2', 'PRINT', '喷码', { codingPoint: true }),
    ]),
  },
}))

describe('OperationListView', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'zh-CN'
  })

  it('显示工段、标志和每类参数的个数；只有查看权限时不能新建，操作是“查看”', async () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    useSessionStore().me = {
      username: 'u', displayName: 'U', locale: 'zh-CN', mustChangePassword: false,
      permissions: ['masterdata.operation.read'], passwordNotice: null, passwordExpiresInDays: null,
    }
    const wrapper = mount(OperationListView, { global: { plugins: [pinia, i18n, ElementPlus] } })
    await flushPromises()
    const text = wrapper.text()
    expect(text).toContain('正极涂布')
    expect(text).toContain('正极')
    expect(text).toContain('报工工序')
    expect(text).toContain('赋码工序')
    expect(text).toContain('结果 2 · 设备过程 5')
    expect(text).toContain('查看')
    expect(wrapper.find('[data-test=create]').exists()).toBe(false)
  })
})
