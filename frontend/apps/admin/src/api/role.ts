// 角色管理接口。
import type { components } from './schema'
import { request } from './http'

type Schemas = components['schemas']
export type RoleView = Schemas['RoleView']
export type CreateRole = Schemas['CreateRole']
export type UpdateRole = Schemas['UpdateRole']
export type RolePermissionsView = Schemas['RolePermissionsView']
export type RoleUserView = Omit<Schemas['RoleUserView'], 'orgUnitName'> & { orgUnitName: string | null }
export type PermissionModule = Schemas['ModuleNode']
export type PermissionGroupNode = Schemas['GroupNode']

const BASE = '/api/platform/roles'

export const roleApi = {
  permissionTree: () => request<PermissionModule[]>('GET', '/api/platform/permissions'),
  list: () => request<RoleView[]>('GET', BASE),
  create: (body: CreateRole) => request<RoleView>('POST', BASE, { body }),
  update: (id: string, body: UpdateRole) => request<RoleView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: string) => request<void>('DELETE', `${BASE}/${id}`),
  copy: (id: string, code: string, name: string) =>
    request<RoleView>('POST', `${BASE}/${id}/copy`, { body: { code, name } }),
  permissions: (id: string) => request<RolePermissionsView>('GET', `${BASE}/${id}/permissions`),
  savePermissions: (id: string, permissions: string[], version: number) =>
    request<RolePermissionsView>('PUT', `${BASE}/${id}/permissions`, { body: { permissions, version } }),
  users: (id: string) => request<RoleUserView[]>('GET', `${BASE}/${id}/users`),
  addUsers: (id: string, userIds: string[]) => request<void>('POST', `${BASE}/${id}/users`, { body: { userIds } }),
  removeUser: (id: string, userId: string) => request<void>('DELETE', `${BASE}/${id}/users/${userId}`),
}
