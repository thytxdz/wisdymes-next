import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { describe, expect, it, vi } from 'vitest'
import { i18n } from '@/locales'
import { useSessionStore } from '@/stores/session'
import RolePermissionDialog from './RolePermissionDialog.vue'

vi.mock('@/api/role', () => ({
  roleApi: {
    permissionTree: vi.fn().mockResolvedValue([
      {
        code: 'masterdata',
        label: '主数据',
        groups: [
          {
            code: 'masterdata.material',
            label: '物料',
            actions: [
              { permission: 'masterdata.material.read', action: 'read', label: '查看' },
              { permission: 'masterdata.material.delete', action: 'delete', label: '删除' },
            ],
          },
        ],
      },
    ]),
    permissions: vi.fn().mockResolvedValue({ all: false, permissions: [], version: 0 }),
    savePermissions: vi.fn(),
  },
}))

describe('RolePermissionDialog', () => {
  it('自己没有的权限不能勾选（不能授予别人）', async () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    useSessionStore().me = {
      username: 'u',
      displayName: 'U',
      locale: 'zh-CN',
      mustChangePassword: false,
      permissions: ['masterdata.material.read', 'platform.role.edit'],
      passwordNotice: null,
      passwordExpiresInDays: null,
    }
    const wrapper = mount(RolePermissionDialog, {
      props: { modelValue: false, role: { id: 1, name: '仓库' } as never, editable: true },
      global: { plugins: [pinia, i18n, ElementPlus], stubs: { teleport: true } },
    })
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    const read = wrapper.find('[data-test="masterdata.material.read"] input')
    const del = wrapper.find('[data-test="masterdata.material.delete"] input')
    expect(read.attributes('disabled')).toBeUndefined()
    expect(del.attributes('disabled')).toBeDefined()
  })
})
