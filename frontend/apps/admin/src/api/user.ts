// 用户管理接口。密码只在新建和重置时提交，任何接口都不会返回密码。
import type { components, paths } from './schema'
import { request } from './http'

type Schemas = components['schemas']
/** 生成的类型把可以为空的字段写成了必有的，这里改正 */
export type UserView = Omit<Schemas['UserView'], 'orgUnitId' | 'orgUnitName' | 'lockedUntil'> & {
  orgUnitId: number | null
  orgUnitName: string | null
  lockedUntil: string | null
}
export type CreateUser = Schemas['CreateUser']
export type UpdateUser = Omit<Schemas['UpdateUser'], 'orgUnitId'> & { orgUnitId?: number | null }
export type UserPage = Omit<Schemas['PageResultUserView'], 'items'> & { items: UserView[] }
export type UserSearch = NonNullable<paths['/api/platform/users']['get']['parameters']['query']>

const BASE = '/api/platform/users'

export const userApi = {
  search: (query: UserSearch) => request<UserPage>('GET', BASE, { query }),
  get: (id: number) => request<UserView>('GET', `${BASE}/${id}`),
  create: (body: CreateUser) => request<UserView>('POST', BASE, { body }),
  update: (id: number, body: UpdateUser) => request<UserView>('PUT', `${BASE}/${id}`, { body }),
  remove: (id: number) => request<void>('DELETE', `${BASE}/${id}`),
  resetPassword: (id: number, password: string) =>
    request<void>('POST', `${BASE}/${id}/reset-password`, { body: { password } }),
  unlock: (id: number) => request<void>('POST', `${BASE}/${id}/unlock`),
}
