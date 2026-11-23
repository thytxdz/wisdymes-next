import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { materialApi } from '@/api/material'
import { useSessionStore } from '@/stores/session'
import MaterialListView from './MaterialListView.vue'

// 用户在"设置"里把物料类型的初始值设成了"物料"，并隐藏了"规格型号"列
vi.mock('@/api/viewSetting', () => ({
  viewSettingApi: {
    get: vi.fn().mockResolvedValue({
      search: { defaults: { type: 'PURCHASED' } },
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
          revision: null,
          groupId: '1',
          groupCode: 'RAW',
          groupName: '原材料',
          type: 'PURCHASED',
          unit: 'kg',
          status: 'DRAFT',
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

function mountAs(permissions: string[], scope?: 'product' | 'material') {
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
  return mount(MaterialListView, { props: { scope }, global: { plugins: [pinia, i18n, ElementPlus] } })
}

describe('MaterialListView', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'zh-CN'
    // 字典名称平时登录后从后端读取，这里直接放进去
    i18n.global.mergeLocaleMessage('zh-CN', { dict: { masterdata: { materialType: { PURCHASED: '物料' } } } })
  })

  it('显示查询结果和物料组名称', async () => {
    const wrapper = mountAs(['masterdata.material.read'])
    await flushPromises()
    expect(wrapper.text()).toContain('NCM811')
    expect(wrapper.text()).toContain('原材料')
  })

  it('按用户的设置：查询条件带上初始值，隐藏的列不显示', async () => {
    const { materialApi } = await import('@/api/material')
    const wrapper = mountAs(['masterdata.material.read'])
    await flushPromises()
    expect(materialApi.search).toHaveBeenLastCalledWith(expect.objectContaining({ type: 'PURCHASED', page: 1 }))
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

  it('有新增权限时显示新建按钮', async () => {
    const wrapper = mountAs(['masterdata.material.read', 'masterdata.material.create'])
    await flushPromises()
    expect(wrapper.find('[data-test=create]').exists()).toBe(true)
  })

  it('草稿显示启用和删除，没有停用；没有删除权限时不显示删除', async () => {
    const full = mountAs(['masterdata.material.read', 'masterdata.material.edit', 'masterdata.material.delete'])
    await flushPromises()
    expect(full.text()).toContain('草稿')
    expect(full.find('[data-test=activate]').exists()).toBe(true)
    expect(full.find('[data-test=deactivate]').exists()).toBe(false)
    expect(full.find('[data-test=delete]').exists()).toBe(true)

    const noDelete = mountAs(['masterdata.material.read', 'masterdata.material.edit'])
    await flushPromises()
    expect(noDelete.find('[data-test=delete]').exists()).toBe(false)
  })

  it('产品页面只查产品，文字用"产品"；物料页面查物料和工装备件', async () => {
    const search = vi.mocked(materialApi.search)
    search.mockClear()
    const product = mountAs(['masterdata.material.read', 'masterdata.material.create'], 'product')
    await flushPromises()
    expect(search.mock.calls.at(-1)?.[0].types).toEqual(['PRODUCT'])
    expect(product.text()).toContain('产品编码')

    mountAs(['masterdata.material.read'])
    await flushPromises()
    expect(search.mock.calls.at(-1)?.[0].types).toEqual(['PURCHASED', 'TOOLING_SPARE'])
  })
})
