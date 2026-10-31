import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { useSessionStore } from '@/stores/session'
import MaterialListView from './MaterialListView.vue'

// 用户在"设置"里把物料类型的初始值设成了原材料，并隐藏了"规格型号"列
vi.mock('@/api/viewSetting', () => ({
  viewSettingApi: {
    get: vi.fn().mockResolvedValue({
      search: { defaults: { type: 'RAW' } },
      columns: [{ key: 'spec', visible: false }],
    }),
  },
}))

vi.mock('@/api/material', async (original) => ({
  ...(await original<typeof import('@/api/material')>()),
  materialApi: {
    search: vi.fn().mockResolvedValue({
      items: [
        {
          id: 1,
          code: 'NCM811',
          name: '正极材料',
          spec: '',
          type: 'RAW',
          unit: 'kg',
          enabled: true,
          remark: '',
          ext: {},
          version: 0,
          updatedBy: 'admin',
          updatedAt: '2026-10-30T08:00:00Z',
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
  useSessionStore().me = { username: 'u', displayName: 'U', locale: 'zh-CN', mustChangePassword: false, permissions }
  return mount(MaterialListView, { global: { plugins: [pinia, i18n, ElementPlus] } })
}

describe('MaterialListView', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'zh-CN'
  })

  it('显示查询结果，物料类型显示为当前语言的名称', async () => {
    const wrapper = mountAs(['masterdata.material.read'])
    await flushPromises()
    expect(wrapper.text()).toContain('NCM811')
    expect(wrapper.text()).toContain('原材料')
  })

  it('按用户的设置：查询条件带上初始值，隐藏的列不显示', async () => {
    const { materialApi } = await import('@/api/material')
    const wrapper = mountAs(['masterdata.material.read'])
    await flushPromises()
    expect(materialApi.search).toHaveBeenLastCalledWith(expect.objectContaining({ type: 'RAW', page: 1 }))
    expect(wrapper.text()).not.toContain('规格型号')
    expect(wrapper.text()).toContain('物料名称')
  })

  it('只有查看权限时不显示新建、导入、导出按钮', async () => {
    const wrapper = mountAs(['masterdata.material.read'])
    await flushPromises()
    expect(wrapper.find('[data-test=create]').exists()).toBe(false)
    expect(wrapper.find('[data-test=import]').exists()).toBe(false)
    expect(wrapper.find('[data-test=export]').exists()).toBe(false)
  })

  it('有编辑权限时显示新建按钮', async () => {
    const wrapper = mountAs(['masterdata.material.read', 'masterdata.material.write'])
    await flushPromises()
    expect(wrapper.find('[data-test=create]').exists()).toBe(true)
  })
})
