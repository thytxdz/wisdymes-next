import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { useSessionStore } from '@/stores/session'
import OrgUnitListView from './OrgUnitListView.vue'

vi.mock('@/api/viewSetting', () => ({
  viewSettingApi: { get: vi.fn().mockResolvedValue({}) },
}))

function org(id: string, code: string, name: string, parentId: string | null) {
  return { id, code, name, parentId, sortOrder: 0, status: 'DRAFT' as const, remark: '', ext: {}, version: 0, updatedBy: 'admin', updatedAt: '2026-11-09T08:00:00Z' }
}

vi.mock('@/api/orgUnit', () => ({
  orgUnitApi: {
    list: vi.fn().mockResolvedValue([org('1', 'F1', '一号工厂', null), org('2', 'MFG', '制造部', '1')]),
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
  return mount(OrgUnitListView, { global: { plugins: [pinia, i18n, ElementPlus] } })
}

describe('OrgUnitListView', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'zh-CN'
  })

  it('按树显示上级和下级', async () => {
    const wrapper = mountAs(['platform.org.read'])
    await flushPromises()
    expect(wrapper.text()).toContain('一号工厂')
    expect(wrapper.text()).toContain('制造部')
  })

  it('只有查看权限时不显示新建和新增下级', async () => {
    const wrapper = mountAs(['platform.org.read'])
    await flushPromises()
    expect(wrapper.find('[data-test=create]').exists()).toBe(false)
    expect(wrapper.find('[data-test=create-child]').exists()).toBe(false)
  })

  it('有新增权限时显示新建和新增下级', async () => {
    const wrapper = mountAs(['platform.org.read', 'platform.org.create'])
    await flushPromises()
    expect(wrapper.find('[data-test=create]').exists()).toBe(true)
    expect(wrapper.find('[data-test=create-child]').exists()).toBe(true)
  })
})
