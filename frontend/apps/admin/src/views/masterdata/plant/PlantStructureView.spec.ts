import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { PlantKind } from '@/api/plant'
import { i18n } from '@/locales'
import { useSessionStore } from '@/stores/session'
import PlantStructureView from './PlantStructureView.vue'

vi.mock('@/api/viewSetting', () => ({
  viewSettingApi: { get: vi.fn().mockResolvedValue({}) },
}))

function unit(id: string, kind: PlantKind, code: string, name: string, parentId: string | null, workshopId: string | null = null) {
  return {
    id, kind, code, name, parentId, workshopId, sortOrder: 0, lineType: kind === 'LINE' ? 'PRODUCTION' : null,
    address: null, status: 'DRAFT' as const, remark: '', ext: {}, version: 0, updatedBy: 'admin', updatedAt: '2026-11-17T08:00:00Z',
  }
}

// 正极线跨匀浆、涂布两个车间
vi.mock('@/api/plant', () => ({
  LINE_TYPES: ['PRODUCTION', 'TRIAL'],
  plantApi: {
    list: vi.fn().mockResolvedValue([
      unit('1', 'SITE', 'S1', '一厂区', null),
      unit('2', 'AREA', 'CATHODE', '正极', '1'),
      unit('3', 'WORKSHOP', 'W-MIX', '匀浆车间', '1'),
      unit('4', 'WORKSHOP', 'W-COAT', '涂布车间', '1'),
      unit('5', 'LINE', 'L-A', '正极线A', '2'),
      unit('6', 'STATION', 'A-MIX-01', '匀浆位', '5', '3'),
      unit('7', 'STATION', 'A-COAT-01', '涂布位', '5', '4'),
    ]),
  },
}))

function mountAs(permissions: string[]) {
  const pinia = createPinia()
  setActivePinia(pinia)
  useSessionStore().me = {
    username: 'u', displayName: 'U', locale: 'zh-CN', mustChangePassword: false, permissions,
    passwordNotice: null, passwordExpiresInDays: null,
  }
  return mount(PlantStructureView, { global: { plugins: [pinia, i18n, ElementPlus] } })
}

describe('PlantStructureView', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'zh-CN'
  })

  it('按产线看时显示工段和产线，产线显示由工位推出来的车间', async () => {
    const wrapper = mountAs(['masterdata.plant.read'])
    await flushPromises()
    expect(wrapper.text()).toContain('正极线A')
    expect(wrapper.text()).toContain('经过车间：匀浆车间、涂布车间')
    // 车间这一层不显示
    expect(wrapper.findAll('.el-tag').map((t) => t.text())).not.toContain('车间')
  })

  it('切换到按车间看时显示车间和车间里的工位，不显示工段', async () => {
    const wrapper = mountAs(['masterdata.plant.read'])
    await flushPromises()
    await wrapper.findAll('[data-test=mode] input')[1]!.setValue(true)
    await flushPromises()
    expect(wrapper.text()).toContain('匀浆车间')
    expect(wrapper.text()).toContain('产线：正极线A')
    // 工段这一层不显示
    expect(wrapper.findAll('.el-tag').map((t) => t.text())).not.toContain('工段')
  })

  it('只有查看权限时不显示新增按钮；有新增权限时显示新增下级', async () => {
    const viewer = mountAs(['masterdata.plant.read'])
    await flushPromises()
    expect(viewer.find('[data-test=create-site]').exists()).toBe(false)
    expect(viewer.find('[data-test=create-child-L-A]').exists()).toBe(false)

    const creator = mountAs(['masterdata.plant.read', 'masterdata.plant.create'])
    await flushPromises()
    expect(creator.find('[data-test=create-site]').exists()).toBe(true)
    expect(creator.find('[data-test=create-child-L-A]').text()).toBe('新增工位')
  })
})
