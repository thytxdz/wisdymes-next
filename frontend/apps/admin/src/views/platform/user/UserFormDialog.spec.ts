import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import UserFormDialog from './UserFormDialog.vue'

const create = vi.fn().mockResolvedValue({})
vi.mock('@/api/orgUnit', () => ({
  orgUnitApi: {
    list: vi.fn().mockResolvedValue([
      { id: '1', parentId: null, code: 'F1', name: '一号工厂', status: 'ACTIVE' },
      { id: '2', parentId: '1', code: 'D1', name: '草稿部门', status: 'DRAFT' },
    ]),
  },
}))
vi.mock('@/api/user', () => ({ userApi: { create: (...a: unknown[]) => create(...a), update: vi.fn() } }))

async function submitWith(defaultOrgUnitId: string | null) {
  create.mockClear()
  const wrapper = mount(UserFormDialog, {
    props: { modelValue: false, user: null, roles: [], defaultOrgUnitId },
    global: { plugins: [i18n, ElementPlus] },
    attachTo: document.body,
  })
  await wrapper.setProps({ modelValue: true })
  await flushPromises()
  const vm = wrapper.vm as unknown as { save: () => Promise<void> }
  await vm.save()
  await flushPromises()
  wrapper.unmount()
  return (create.mock.calls[0]![0] as { orgUnitId?: string }).orgUnitId
}

describe('UserFormDialog', () => {
  it('新建时所属组织默认为左边选中的组织；没选、或选中的组织没启用时为空', async () => {
    expect(await submitWith('1')).toBe('1')
    expect(await submitWith(null)).toBeUndefined()
    expect(await submitWith('2')).toBeUndefined()
  })
})
